# Parchment patterns for AndroidX RecyclerView

The optional `:recyclerview` Android library lays out a regular
`RecyclerView.Adapter` using Parchment's repeating tile groups. RecyclerView
owns its view holders, recycling pool, item decorations, adapter notifications,
nested scrolling and item animations. Use `implementation(project(":recyclerview"))`
in a source build. To try both Maven artifacts locally, run
`./gradlew :library:publishToMavenLocal :recyclerview:publishToMavenLocal`.
The optional artifact ID is `mobi.parchment:parchment-recyclerview`, with the
same version as the core artifact.

```java
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;

GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, Arrays.asList(
        new GridPatternItemDefinition(0, 0, 2, 1),
        new GridPatternItemDefinition(0, 1, 1, 1),
        new GridPatternItemDefinition(1, 1, 1, 1)));
recyclerView.setLayoutManager(new PatternLayoutManager(
        RecyclerView.HORIZONTAL, 8, 1f, Collections.singletonList(group)));
recyclerView.setAdapter(adapter);
new PatternSnapHelper().attachToRecyclerView(recyclerView);
```

Use `RecyclerView.VERTICAL` for a vertical collection. The layout constructor
copies the supplied group definitions. The spacing is in pixels, and the ratio
scales a tile unit on the scroll axis. Each group needs at least one drawable
tile. Width and height derive from the padded viewport breadth. Item decorations
and margins fit inside the tile rectangle. Give the RecyclerView a bounded
viewport in both dimensions.

The groups repeat until the last adapter item, which can end in a partial group.
Scrolling binds only the tiles intersecting the viewport. A focus search can
also prepare the next viewport. `scrollToPosition(position)` reveals an individual
tile, including tiles deep inside a wide group. `PatternSnapHelper` snaps to
the nearest visible group start and flings one group boundary at a time. The
finite content edges bound the final scroll distance. Standard RecyclerView
state restoration retains the group anchor and its offset when data arrive
after the first layout.


Horizontal coordinates follow the physical left edge and increase to the right,
including in RTL layouts. Vertical patterns increase downwards. The module
supports finite data and nonnegative spacing. It uses AndroidX focus search,
reports logical row and column spans for accessibility, and accepts standard
RecyclerView adapters, including ListAdapter and ConcatAdapter.
