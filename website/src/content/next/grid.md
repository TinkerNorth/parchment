# Choose a grid for your collection

Show eight coastal places in three columns with `GridView`, then give the first place a larger tile with `GridPatternView`. Both examples are self-contained Android Views activities using Android’s `ArrayAdapter`. If you have not added the source preview artifact yet, [stage the local preview dependency](/next/guides/start/#test-a-feature-from-your-own-app) first.

| Desired result                                                         | View                                          | What you provide                           |
| ---------------------------------------------------------------------- | --------------------------------------------- | ------------------------------------------ |
| Three places per row, or responsive columns that adapt to window width | [GridView](/next/api/GridView/)               | A fixed count or `parchment_minLaneSize`   |
| One large tile beside two small tiles, followed by a pair              | [GridPatternView](/next/api/GridPatternView/) | A sequence of rectangles in code           |
| The same repeating pattern inside an existing AndroidX collection      | [RecyclerView bridge](/next/guides/bridge/)   | A layout manager for your existing adapter |

## Make a tile for both grids

Save this as `res/layout/place.xml` in the app module. The root `TextView` lets `ArrayAdapter` bind each name directly. A background makes the edges of each tile visible.

```xml
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:minHeight="56dp"
    android:background="?android:attr/colorButtonNormal"
    android:gravity="center"
    android:padding="8dp"
    android:textAppearance="?android:attr/textAppearanceMedium" />
```

## Put three items in each row

Save this screen as `res/layout/coast_grid.xml`. In a vertical grid, a **cell** is one row. With `parchment_numberOfViewsPerCell="3"`, Parchment fits three views across the available width after padding and gaps.

```xml
<mobi.parchment.widget.adapterview.gridview.GridView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/places"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:padding="12dp"
    p:parchment_orientation="vertical"
    p:parchment_numberOfViewsPerCell="3"
    p:parchment_cellSpacing="8dp" />
```

Choose the Kotlin or Java activity below, match its package name to your app’s namespace, and register it in your manifest.

### Kotlin

```kotlin
package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.gridview.GridView

class NextGridActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.coast_grid)
        val places = findViewById<GridView<ArrayAdapter<String>>>(R.id.places)
        val names = arrayOf("Arch", "Bay", "Cove", "Dock", "Elm", "Fort", "Gulf", "Hill")
        places.adapter = ArrayAdapter(this, R.layout.place, names)
    }
}
```

### Java

```java
package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class NextGridJavaActivity extends Activity {
    private static final String[] NAMES =
            new String[] {"Arch", "Bay", "Cove", "Dock", "Elm", "Fort", "Gulf", "Hill"};

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.coast_grid);
        final GridView<ArrayAdapter<String>> places = findViewById(R.id.places);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.place, NAMES);
        places.setAdapter(adapter);
    }
}
```

Run the screen. The first row reads **Arch**, **Bay**, **Cove**. The last row contains only **Gulf** and **Hill**. You can leave the final row incomplete.

## Change direction or adapt to window width

Set `p:parchment_orientation="horizontal"` and `p:parchment_numberOfViewsPerCell="2"` to scroll sideways. Now a cell is a column: **Arch** sits above **Bay**, and **Cove** starts the next column.

To fit more columns or rows automatically as the window grows, replace the fixed count with `p:parchment_minLaneSize="120dp"` (or call `setMinLaneSize` in code). `parchment_minLaneSize` takes precedence over `parchment_numberOfViewsPerCell` and keeps the leading or focused item anchored when the lane count changes. See [Build an adaptive grid](/next/guides/adaptive/) for the sizing formula and live preview.

## Give the first place a larger tile

Use a pattern when items need different shapes. Save the following screen as `res/layout/coast_pattern.xml`. This example scrolls vertically. A ratio of `1.0` gives each grid unit the same height and width.

```xml
<mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/places"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:padding="12dp"
    p:parchment_orientation="vertical"
    p:parchment_cellSpacing="8dp"
    p:parchment_ratio="1.0" />
```

Each `GridPatternItemDefinition(top, left, height, width)` describes one item in grid units. Count from zero at the top left of each group. The order of the definitions determines which adapter items fill the rectangles.

| Item | Top | Left | Height | Width | Place in the first group |
| ---- | --- | ---- | ------ | ----- | ------------------------ |
| Arch | 0   | 0    | 2      | 2     | Large tile on the left   |
| Bay  | 0   | 2    | 1      | 1     | Upper right              |
| Cove | 1   | 2    | 1      | 1     | Lower right              |

In a horizontal `GridPatternView` (`p:parchment_orientation="horizontal"`), height is the cross axis, so a stacked pair of 1×1 tiles increments `top` (`(0, 0, 1, 1)` and `(1, 0, 1, 1)`) rather than `left`.

### Kotlin

```kotlin
package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView

class NextPatternActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.coast_pattern)
        val places = findViewById<GridPatternView<ArrayAdapter<String>>>(R.id.places)
        val names = arrayOf("Arch", "Bay", "Cove", "Dock", "Elm", "Fort", "Gulf", "Hill")

        val feature = listOf(
            GridPatternItemDefinition(0, 0, 2, 2),
            GridPatternItemDefinition(0, 2, 1, 1),
            GridPatternItemDefinition(1, 2, 1, 1),
        )
        val pair = listOf(
            GridPatternItemDefinition(0, 0, 1, 1),
            GridPatternItemDefinition(0, 1, 1, 1),
        )
        places.addGridPatternGroupDefinition(feature)
        places.addGridPatternGroupDefinition(pair)
        places.adapter = ArrayAdapter(this, R.layout.place, names)
    }
}
```

### Java

```java
package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class NextPatternJavaActivity extends Activity {
    private static final String[] NAMES =
            new String[] {"Arch", "Bay", "Cove", "Dock", "Elm", "Fort", "Gulf", "Hill"};

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.coast_pattern);
        final GridPatternView<ArrayAdapter<String>> places = findViewById(R.id.places);
        final List<GridPatternItemDefinition> feature =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1));
        final List<GridPatternItemDefinition> pair =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1));
        places.addGridPatternGroupDefinition(feature);
        places.addGridPatternGroupDefinition(pair);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.place, NAMES);
        places.setAdapter(adapter);
    }
}
```

## Verify the repeat

The first group consumes three names. The second starts a fresh grid two units wide, so **Dock** and **Elm** each take half the available space after the gap. Then the pattern starts again. **Fort** gets the next large tile, with **Gulf** and **Hill** beside it.

If you see one full-width item per row, check that you added a group to the inflated view before setting the adapter. Use nonnegative offsets and positive sizes; Parchment ignores invalid rectangles and copies valid definitions when you add a group. To replace a pattern, call `clear()` and then add the new groups.

For changes to the places themselves, see [adapter updates](/next/guides/update-data/). To restart a mosaic cleanly at chapter boundaries, see [restarting a mosaic at chapter boundaries](/next/guides/restarting-a-mosaic-at-chapter-boundaries/). For a horizontal repeating pattern with complete XML, Kotlin, and Java, open the [pattern grid sample](/next/samples/pattern-grid/).
