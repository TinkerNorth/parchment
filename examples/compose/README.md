# Parchment examples in Compose

## Run the gallery

The [gallery](src/androidTest/java/mobi/parchment/compose/GalleryActivity.kt) runs in the example’s development test APK. Its activity and resources stay in the `androidTest` source set. From the repository root, with one Android device or emulator connected, run the following commands.

```sh
./gradlew -p examples/compose :assembleDebugAndroidTest
adb install -r -t examples/compose/build/outputs/apk/androidTest/debug/parchment-compose-example-debug-androidTest.apk
adb shell am start -W -n mobi.parchment.compose.test/mobi.parchment.compose.GalleryActivity
```

Tap **Pattern grid** to switch layouts. The same numbered cards appear in a vertical list, horizontal shelf, fixed grid, pattern grid, masonry grid, justified rows, masked carousel and two-layer parallax view. Scroll sideways in the shelf and carousel. Scroll vertically in the other layouts. The [device test](src/androidTest/java/mobi/parchment/compose/GalleryActivityTest.kt) visits all eight choices and returns to the pattern grid.

### Open the masonry comparison

With the development test APK installed, open **Masonry grid** in **Compose**
at **Print 01**. Leave **5 prints** unchecked for the full 48-print album.

```sh
adb shell am start -S -W -n mobi.parchment.compose.test/mobi.parchment.compose.GalleryActivity \
  --es scene masonry-compose
```

The `-S` option stops the gallery test app first, clearing any edits.
Without it, Android can leave the previous scene on screen.
Replace `masonry-compose` with `masonry-views` to open the same prints in
**Views**. To select a scene by URI, keep the explicit component and replace
`--es scene masonry-compose` with
`-a android.intent.action.VIEW -d parchment://gallery/masonry-compose`.
The test APK registers no browser link.

A fresh launch without a selection, with an unknown name or with both forms
opens **Pattern grid** in **Views**. Changing the layout, renderer or
**5 prints** setting and rotating keeps your choices. The [launch tests](src/androidTest/java/mobi/parchment/compose/GalleryLaunchTest.kt)
compare visible print IDs, captions and full and clipped card bounds under
the same system animator duration scale. They also check where the teal
artwork starts on **Print 01**.

### Compare the same prints

On narrow screens, **5 prints** sits below the renderer choices. In a short
window, scroll the controls above the prints to reach the layout picker or
the hint. The prints keep their own scrolling area. The [window tests](src/androidTest/java/mobi/parchment/compose/GalleryControlsTest.kt)
check the controls at normal and double text size, including right-to-left
layouts and a 320 dp square window. At 320 dp wide with text doubled,
select each layout. The full name, including **Masked carousel**, should
fit on one line with room for the arrow in either reading direction.

All eight layouts offer two renderers. **Views** hosts an Android widget
inside Compose. **Compose** draws the same numbered prints using Compose
children. Both use the same IDs, colors, labels and dimensions. Switching
renderers or changing the album starts again at **Print 01**.

1. Choose **Pattern grid** with **Views** and leave **5 prints** unchecked.
   Swipe up through the 48 prints. Switch to **Compose** and check that the
   first large print and the two smaller prints beside it line up as before.
2. Check **5 prints**. Visit the end, switch back to **Views** and compare
   the last two prints. Neither renderer should show a sixth print.
3. Repeat with **Justified rows**. Compare the row breaks and how much of
   the final row is filled.
4. Choose **Masonry grid**. Widen the window to fit another column. The grid
   adds a second column at about 320 dp of available width and a third at
   about 480 dp. In both reading directions, **Print 01** starts on the
   left. In RTL, captions follow the grid’s reading direction. Switch to
   **Justified rows** and the first print starts on the right in RTL. The
   [comparison test](src/androidTest/java/mobi/parchment/compose/GalleryComparisonTest.kt)
   checks visible print IDs, text and pixel bounds for both album sizes.
   To compare the same positions after moving, run the
   [scrolled masonry check](#compare-scrolled-masonry).
5. Choose **Masked carousel**. Compare the centered label inside the narrow
   preview with the full print as you swipe sideways. The preview clips the
   original card while its artwork keeps the same width. In **Compose** with
   **5 prints**, use an accessibility service's forward scroll action to see
   later prints and backward to return. On a 320 dp wide strip, Print 03
   comes into view on the first advance.
   With a keyboard, Tab from **5 prints** into the carousel. Follow the
   white outline with the arrow keys or D-pad to Print 05 and back to
   Print 01. Each focused print opens to its full width.
6. In **Parallax**, scroll the numbered prints and compare the translucent
   bands behind them. The 160dp foreground prints and 96dp background bands
   share IDs. With system animations disabled the background switches scenes
   without sliding. Only the foreground carries labels.
7. Compare **Vertical list** and **Horizontal shelf** with their Compose
   equivalents, `LazyColumn` and `LazyRow`. Choose **5 prints** and widen
   the shelf until all five fit. Both renderers center the group when
   space remains. The first print stays on the left in either reading
   direction. In **Fixed grid**, each row of equal-width cells is
   centered. The last two prints share the middle of the row.
8. With TalkBack active, swipe right through the picker, renderer buttons,
   album size and print labels. Double-tap to switch renderers and swipe
   up with two fingers to scroll. Record any missing labels, repeated
   announcements or controls that trap focus. Spoken feedback needs this
   manual check.

## Run the showcase

The standalone [Showcase app](showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity.java)
is the Jetpack Compose editorial twin of the pure-Java `:sample` app. It opens
on a coastal [home screen](showcase/src/main/java/mobi/parchment/showcase/ui/stages/home/CoastalHomeScreen.kt)
sharing `:sample`’s Nord Coastal palette, artwork prints, and typography, and
launches seven offline stages (`G1–G6` plus `Custom Studio`) covering shelves,
pattern/masonry/justified grids, all five Material 3 carousel presets (horizontal,
vertical, circular, and auto-play), nested sticky sections and accordions,
1,000,000-row jumps, paired parallax, playback focus, all seven 3D spatial
presets (`CoverFlow`, `Cylinder`, `Cube`, `Book Flip`, `Accordion`, `Helix`, and
`Card Deck` with interactive in-card actions), simulated `Book`/`Tabletop` fold
postures, and a collapsible live engine switcher comparing
`:parchment-compose-native`, `:parchment-compose`, and Compose Foundation. Use
JDK 21, Android SDK platforms 37 and 37.1, and `adb` on your path with one
device or emulator running API 24 or later. From the repository root, build,
install, and launch **Parchment Showcase**.

```sh
./gradlew -p examples/compose :showcase:assembleDebug
adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity
```

For production performance profiling, build the R8-minified APK with bundled
ART baseline and startup profiles using
`./gradlew -p examples/compose :showcase:assembleRelease`.
To check all named declarations, including private helpers, run
`./gradlew -p examples/compose :showcase:compileReleaseKotlin -PparchmentComposeMetrics=true --rerun-tasks`
followed by
`python3 -B scripts/check_compose_metrics.py examples/compose/showcase/build/compose-metrics --include-non-public`.

Expect zero unstable named classes. Every named restartable composable
should be skippable. The percentage excludes non-restartable functions
and unnamed lambdas.

The [showcase build](showcase/build.gradle.kts) compiles against the local
core, [Parchment Compose](../../compose/README.md), and
[Parchment Native Compose](../../compose-native/README.md) libraries. For
module guides across the Jetpack build, see
[Parchment Native Compose](../../compose-native/README.md),
[Parchment Compose](../../compose/README.md), and
[Coroutines for native collections](../../coroutines/README.md). Run the
[Showcase tests](showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt)
and [editorial parity tests](showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseEditorialParityTest.kt)
on an attached device or emulator with
`./gradlew -p examples/compose :showcase:connectedDebugAndroidTest`.

### Check navigation and state restoration

The [app shell](showcase/src/main/java/mobi/parchment/showcase/ui/shell/ShowcaseAppShell.kt)
keeps saveable state by stage. On TV the navigation rail and content share one
[overlay host](showcase/src/main/java/mobi/parchment/showcase/ui/kit/ShowcaseOverlay.kt).
The topmost layer owns focus while it is open. A focused card deck can consume
gamepad B for undo. Otherwise B and Escape dismiss the current layer before
returning to the home screen.

[Lifecycle tests](showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseProcessDeathAndConfigSoakTest.kt)
exercise recreation, an edited draft, large text, night mode, and trim callbacks.
To verify Android process death separately, build the debug APK, then run the
following from the repository root on a disposable emulator with no existing
showcase installation. Set `ANDROID_SERIAL` to the emulator you intend to test.
The check installs the app, chooses View Host, backgrounds the task, verifies
the old process exits, and checks the restored engine in a new process before
uninstalling the app.

```sh
python3 -B scripts/check_showcase_launch.py --verify-process-death
```

Both APK variants include the font and palette notices in `assets/licenses/`.
The [APK verifier](../../scripts/check_showcase_apk.py) checks each notice
against the repository copy.

## A horizontal shelf

This consumer embeds a free-scrolling horizontal Parchment list in `AndroidView`. It uses an ordinary Android `Adapter` for the cards. A screen owns one `ShelfStateStore` and passes a stable ID for each shelf. Give each card a stable adapter ID when its position can change.

```kotlin
@Composable
fun PrintShelf(shelfId: Long, prints: Adapter, modifier: Modifier = Modifier) {
    val shelves = rememberShelfStateStore()
    ParchmentShelf(shelfId, prints, shelves, modifier)
}
```

For several shelves on one screen, call `rememberShelfStateStore()` above their lazy list and pass that store to each `ParchmentShelf`. Keep the adapter instance across ordinary recompositions. The native list keeps selection, reading position and focus by shelf ID. The saver includes that history in the Activity's saved state. When AndroidView resets or releases a view, the outgoing adapter detaches and the store captures its state. [Wrapper](../../compose/src/main/java/mobi/parchment/compose/ParchmentShelf.kt) · [AndroidView lifecycle](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose)

The [local Compose library](../../compose/README.md) supplies the AndroidView wrapper and [the shelf saver](../../compose/src/main/java/mobi/parchment/compose/ShelfState.kt). The example resolves the core library from this checkout through a Gradle composite build and uses the same JDK 21 daemon as the library. Its Compose UI 1.13.1 dependency requires Android API 37.1 to compile. The consumer runs on API 24 or newer. With an attached device, run the consumer test from the repository root.

```sh
./gradlew -p examples/compose connectedDebugAndroidTest
```

The device tests switch between two 40-card shelves in the same Android view and recreate the Activity. They check that the leading cards remain at −24 and −41 pixels and that each shelf keeps its selected stable ID. Removing the shelf from composition releases its adapter. Showing it again restores its history in a new view. [Consumer test](src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt)

## A native carousel frame

The internal [NativeCarousel](src/main/java/mobi/parchment/widget/adapterview/NativeCarousel.kt)
uses the same finite card geometry as `MaskedCarouselView`. This fixture belongs
to the library group so it can exercise the internal engine directly. Applications
can use the public `LazyParchmentCarousel` API in the native Compose preview.

Give the fixture a bounded
viewport, a logical pixel offset and one Compose child per card. The hero
preset shows one large card and a preview. Multi-browse fits several large
cards when space permits. The preview reveals the center of the full-size
child. A rounded clip follows the changing window. Compose supplies the
mask here. The shader option in `CarouselStyle` applies to the Android View.

The [comparison](src/androidTest/java/mobi/parchment/widget/adapterview/NativeCarouselTest.kt)
checks the visible edges and source positions against the View in both
layout directions. It also samples pixels at a rounded corner and in a gap.

Drag left in LTR or right in RTL to reveal later cards. A positive
`scroll.state.scrollBy` delta advances in either layout direction. The
strip scrolls freely between finite ends. Call `jump(position)` for a
full-size card or `jump(position, physicalLeft)` to align the exposed
edge in pixels within the available range. At the tail the preview moves
to the leading side so the last card can open fully.

The carousel describes one row with a column per card. Compose's
`ScrollToIndex` action takes a zero-based index in album order. Request 4
in the five-print album to reveal Print 05 at full width. Request 0 to
return to Print 01. In the Views gallery, use `scrollToPosition(4)`
and `scrollToPosition(0)`. Widen the strip until it shows four full
prints and one preview. Both requests should open the preview at
the opposite end. Repeat in a right-to-left layout.

Invalid indices, collapsed viewports and actions
retained from a disposed host return `false` without moving the strip.

Android accessibility services can scroll the collection forward and
backward. The physical action for later cards is right in LTR and left
in RTL. The [gallery tests](src/androidTest/java/mobi/parchment/compose/GalleryComparisonTest.kt)
exercise these Android actions separately from the Compose index action.
They do not establish which commands or spoken prompts a screen reader offers.

Card content owns keyboard focus and its visual indicator. The
[gallery cards](src/androidTest/java/mobi/parchment/compose/GalleryCards.kt)
opt into focus for the carousel. In left-to-right layouts, Right advances
and Left returns. In right-to-left layouts, Left advances and Right returns.
Tab and Shift+Tab follow album order and can leave the strip at its ends.

When a focused card is clipped, the carousel reveals it. Focus can move
between fully visible cards without scrolling. During a search beyond the
visible cards, the layout places one adjacent card outside the clip and
removes that temporary placement when the search ends. The
[keyboard tests](src/androidTest/java/mobi/parchment/widget/adapterview/CarouselFocusTest.kt)
cover reversal, resize, free scrolling with focus and failed searches.
On Android TV the screen can request a preferred position for focused
items. The carousel uses its own card positions so a second scroll
cannot crop the print just opened by the D-pad. Try moving right and
back with the remote, then repeat in RTL with the directions reversed.

## Compare scrolled masonry

Switching renderers starts a new album view. To compare the same scroll
positions, the [device test](src/androidTest/java/mobi/parchment/compose/ScrolledMasonryTest.kt)
plays the same sequence on each renderer with 48 prints. After installing
the [gallery test APK](#run-the-gallery), run this on one connected device.

```sh
adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
```

In each reading direction the test moves 17 pixels, reverses, and
jumps to **Print 33** with 13 pixels cropped from its top. It moves
again, reverses and returns to **Print 01**. It checks the width one
pixel below the two-column threshold, exactly at it and one pixel
above it. The threshold is twice the rounded width of a 160 dp column.

The [captures](src/androidTest/java/mobi/parchment/compose/GalleryPrint.kt)
compare stable IDs, captions, full artwork and the part inside the grid.
The test also samples the paint at the edge of the card. Change direction
with **Print 33** still cropped and its column and scroll position stay
fixed. The test checks the caption’s layout direction separately. In a shorter
grid, **Print 04** starts just outside the bottom edge. Scrolling reveals
exactly 17 pixels of it. Reversing hides it again.

The gallery requests physical columns from the internal
[Compose layout](src/main/java/mobi/parchment/widget/adapterview/AdaptiveMasonry.kt)
to match `MasonryGridView`. The [Foundation comparison](src/androidTest/java/mobi/parchment/widget/adapterview/AdaptiveMasonryTest.kt)
keeps the default logical placement. It starts on the right in RTL,
just like `LazyVerticalStaggeredGrid`.

### Resize a masonry window

In **Views** or **Compose**, keep the same album open while you widen and narrow the
window. An earlier print can appear in a neighboring column. Return to
the original width and the print you were reading should return to the
same height, even if the grid briefly ran out of room.

The [resize tests](src/androidTest/java/mobi/parchment/compose/MasonryResizeTest.kt)
start with 13 pixels cropped from **Print 33**, add a column by widening
the window one pixel, then reverse the change in both renderers. They also compare the
visible prints with direct jumps at the two- and three-column thresholds.
The [Compose layout tests](src/androidTest/java/mobi/parchment/widget/adapterview/AdaptiveMasonryResizeTest.kt)
and [View tests](../../library/src/test/java/mobi/parchment/widget/adapterview/MasonryLayoutManagerTest.java)
check that scrolling, jumping or editing the album takes precedence over
the earlier reading position.

### Scroll masonry with Android accessibility actions

After installing the [gallery test APK](#run-the-gallery), run the
[accessibility tests](src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt)
from the repository root with one emulator connected.

```sh
adb shell am instrument -w -e class mobi.parchment.compose.MasonryAccessibilityTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
```

The tests use the Android accessibility node for **Print 01** to find a
scrollable ancestor. A forward action reveals **Print 05** beside
**Print 04**. A backward action restores **Print 01** and **Print 02**.
At each stop the tests check for one visible Android node per named
caption covering its print’s center. The node can describe the text or
the whole card. At **Print 48**, another forward action must be
unavailable. The four tests cover both renderers in each reading direction.

The Compose grid reports a vertical scroll range as it discovers the
album. Reading the range does not require laying out the remaining
photos. Use a screen reader separately to check the spoken labels and
focus order.

## Justified photo rows

The internal [JustifiedViewport](src/main/java/mobi/parchment/widget/adapterview/JustifiedViewport.kt)
uses the same row index as the View. Give it a width, target row height and
gap in pixels, plus an immutable snapshot of photo aspect ratios. A cold
jump reads ratios through the requested row and the index’s lookahead.
Returning to a packed row reuses that work.

Use `append` only when the previous photos keep their order and ratios.
Adding a photo can change where an earlier row ends. The
[viewport tests](src/androidTest/java/mobi/parchment/widget/adapterview/JustifiedViewportTest.kt)
check this reflow, gaps, one-pixel intersections and a jump into an album
of 100,003 photos.

The internal [LazyJustifiedGrid](src/main/java/mobi/parchment/widget/adapterview/LazyJustifiedGrid.kt)
uses this index in a bounded vertical `LazyLayout`. Keep one grid per host.
Supply a single composable child for each photo. Only intersecting photos
are composed and measured. Each keeps its full size as it crosses the
viewport edge. In a right-to-left layout, a short final row starts on the
right. The [grid tests](src/androidTest/java/mobi/parchment/widget/adapterview/LazyJustifiedGridTest.kt)
also exercise scrolling through a gap without a visible child.

Supply stable photo IDs and a lookup for the same snapshot. After the first
nonzero measurement, `jump(position, edge)` places a row at a signed
distance from the top, within the available scroll range. A negative edge
clips the row. Distant jumps read aspect ratios through the requested row
and its lookahead. They compose only photos that intersect the destination.

Use `grid.append(next)` when the old photos keep their IDs, order and
ratios. The first visible photo keeps its signed edge through an append or
width change, within the new bounds. A viewport entirely inside a gap
uses the nearest row. A temporary zero dimension defers restoration.

### Scroll justified rows

Switching renderers in the gallery resets the album. To replay the same
moves in Views and Compose, install the [test APK](#run-the-gallery) and run

```sh
adb shell am instrument -w -e class mobi.parchment.compose.ScrolledJustifiedTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
```

Expect `OK (1 test)`. The [comparison](src/androidTest/java/mobi/parchment/compose/ScrolledJustifiedTest.kt)
scrolls 17 pixels and back, then jumps to **Print 33** with 13 pixels
cropped. With that row aligned at the top, scrolling back one pixel
reveals the last pixel of **Prints 29–31**. From the same alignment,
scrolling forward one pixel reveals the first pixel of **Prints 34–36**.
These narrow strips show the card margins before the artwork appears.

The test then reaches **Print 48** alone in the last row. That print starts on
the left in a left-to-right window and on the right in a right-to-left
window. The test compares the visible IDs, captions, full and clipped
bounds, and pixels at the artwork edges before returning to the start.

## One native mosaic group

The internal [MosaicGroup](src/main/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicPattern.kt) experiment places Compose children directly. It shares the core package to read the same integer pixel bounds as the pattern hosts. Supply a bounded width for vertical patterns or a bounded height for horizontal patterns. Emit one child per tile in order. An incomplete group uses the furthest occupied edge of its children. If the group is too long, it clips the tiles at the viewport edge.

Keep the same `MosaicPattern` while the tile definitions and orientation stay the same. It takes a private snapshot once and reuses the measured geometry until the breadth, spacing or ratio changes.

The [device test](src/androidTest/java/mobi/parchment/compose/MosaicGroupTest.kt) checks each child’s label and bounds. Horizontal groups follow the layout direction. Vertical groups keep their physical columns. This example measures every child in a single group and provides no scrolling, recycling or state restoration.

## Repeating groups in a lazy list

The internal [mosaicGroups](src/main/java/mobi/parchment/compose/LazyMosaic.kt) helper adds one lazy list item per pattern group. Supply a `LazyMosaic` with the pattern, tile spacing in pixels and aspect ratio. Use a vertical pattern inside `LazyColumn` or a horizontal one inside `LazyRow`. The list owns scrolling and spacing between groups. The helper supplies the zero-based tile index to the content block, including the last partial group. Keep the pattern instance stable so Compose can reuse groups with the same content type.

The [device test](src/androidTest/java/mobi/parchment/compose/LazyMosaicTest.kt) places 100,003 tiles between a header and a footer. It checks list offsets, tile coordinates and reuse after scrolling and jumping to distant groups. A visible group measures all its tiles, including any outside the viewport. Keep groups small.

Use `mosaicGroups` for fixed order. For edits, pass a list of unique, stable IDs to `keyedMosaicGroups`. The helper keys siblings where it emits them. An item that changes position within its group retains its local state. Moving into another group creates a fresh composition and resets tile-local `rememberSaveable` state.

Call `keyedMosaicGroups` once per chapter to restart the pattern after a partial group. For a pinned heading, emit a `stickyHeader` before each chapter. Give each group a stable lazy list key with `groupKey = { group -> "$chapterId/$group" }`. Keep heading and group keys unique across the list and use values Android can save. The [section test](src/androidTest/java/mobi/parchment/compose/MosaicSectionTest.kt) checks heading push-off and keeps an edit in the second chapter when the first grows and shrinks.

Mark pinned headings with `heading()` and give each focusable card a meaningful label. The [focus test](src/androidTest/java/mobi/parchment/compose/MosaicFocusTest.kt) follows D-pad input across chapters and into a new group in both layout directions. It checks Android’s accessibility nodes and confirms that the heading can take accessibility focus while the card keeps input focus. Spoken traversal order still needs a screen reader check.

Keep edits that must follow a tile above the lazy list. The [identity test](src/androidTest/java/mobi/parchment/compose/MosaicTileIdentityTest.kt) saves one draft with its ID and checks it after insertion, removal and reordering. Avoid sharing a `SaveableStateHolder` across tile slots. During a move, both groups can register the same ID before the old slot leaves composition.

## Restoring a mosaic anchor

The internal [anchor](src/main/java/mobi/parchment/compose/MosaicAnchor.kt) saves a stable tile ID, its previous position and its signed distance from the padded leading edge. A negative distance records a clipped tile. Pass `null` to `positionIn` while data is loading. Once the full data snapshot is ready, provide an ID lookup for that same order. A lookup limited to the visible window can mistake a distant move for a deletion.

If the item was deleted, the anchor keeps the previous position up to the new last item. An empty snapshot returns `-1`. The [device test](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicAnchorTest.kt) recreates the Activity and uses the resolved position and edge with the core pixel index. The lazy lists still manage their own scroll positions.

The [item-level test](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicItemWindowTest.kt) selects the first visible tile in adapter order. A sibling can start closer to the top of the screen. A viewport entirely inside a gap has no anchor. This test uses a fixed-size `LazyLayout` and moves between prescribed pixel offsets.

The internal [VerticalMosaic](src/main/java/mobi/parchment/widget/adapterview/gridpatternview/VerticalMosaic.kt)
measures only tiles that intersect its bounded viewport. Supply a
`LazyLayoutItemProvider` snapshot and a nonempty vertical pattern. Keep the
same instance for one host. Each snapshot must keep its own item order.
After measurement, `jump(position, edgeFromPadding)` places a tile at the
requested signed edge within the content bounds.

For edits, start with `KeyedMosaicItems` and call `submit` with the next
complete snapshot. The first visible tile in adapter order keeps its ID
and signed edge across moves and width changes, within the new bounds.
If the ID disappeared, the old position or the new last item takes its place.
Pass `null` to show a blank viewport while loading. A zero width or height
pauses scrolling and placement until the viewport reopens. The saved ID
and clipped edge survive moves during either pause. Even between host
attachments, `null` preserves the anchor and an empty snapshot clears it.
After an empty snapshot, the next set of tiles starts at the top. The
[mutation tests](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicMutationTest.kt)
check the visible tile’s ID, new index and clipped edge after a move.
They also check focus when the tile stays visible.

The same window handles vertical scrolling. Positive `scroll.scrollBy`
deltas advance toward later rows. It keeps fractional input between calls
and returns only the distance available at either edge. A viewport inside
a blank row can keep scrolling with no tiles placed. The
[scroll tests](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicScrollTest.kt)
cross a blank row, clamp after a resize and move one pixel at a time beyond
the 32-bit pixel range.

The [semantics tests](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicSemanticsTest.kt)
check the grid dimensions, vertical scroll range and viewport length.
Use a stable key to look up its current index and scroll to the tile.
Tile content supplies its own label and focus target. Left and right move
between visible physical columns in both layout directions. For up or down,
the prototype temporarily places the nearest occupied edge beyond the
viewport. It compares the focused rectangle before and after the search.
When focus moves outside the viewport in the requested direction, the
window scrolls to that edge. A callback can return a result without
moving focus. The temporary placements are removed even if the callback
throws. The tests dispatch D-pad events across a blank row and back to
the same tile. This experiment checks one adjacent row at a time.

The [sparse comparison](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/SparseMosaicTest.kt)
gives the View, AndroidView wrapper, grouped list and item-level layout the
same 262,144 tiles. Each group has 64 tiles separated by empty rows. Only
one tile intersects the viewport. The test jumps to tile 64,037, returns to
the start and restores the captured ID and clipped edge. Each host draws
the same opaque tile color for a given ID. At every stop the test checks
the full tile rectangle and all pixels in a cleared 96 × 48 software bitmap.
This catches a stale fill even when the ID and bounds are correct.

The [shared workload](src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview/SparseWorkload.kt)
installs one renderer in a plain `ComponentActivity`. Its suspending observer
controls when to sample each stop. The first two observed anchors determine
where the return and restoration jumps land.
The test harness handles forced layout, drawing, assertions and removing the
host. Only the Android tests include this source root in the example library.

Each renderer logs one JSON object for each of `start`, `jump`, `return`
and `restore`. The counters reset before each jump. `viewCreates` and
`viewBinds` track the adapter. `tileApplies` counts committed tile
`SideEffect` callbacks. `activeEffects` counts live tile effects across
stops, including any retained offscreen, and must reach zero on removal.
The grouped list measures the whole group. The item-level layout measures
the intersecting tile. `placements` counts View `onLayout` or Compose
`onPlaced` calls. `draws` counts tile callbacks during software drawing,
which can repeat or include clipped tiles. Frame timing and allocations
need a separate release run on physical hardware with pixel checks and
logging outside the measured window.

Save just the JSON objects from one untimed pass in `stops.jsonl`, one
per line. Keep each renderer’s four stops together in their original order.
From the repository root, run
`python3 scripts/check_mosaic_trial.py stops.jsonl`. The check accepts the
four renderers in any order and verifies all 16 tile IDs, full rectangles
and counter fields. A reused tile can appear without another draw callback.
Check the rendered pixels separately.

Use stable IDs for keys. Return the same `getContentType` value for items
that can reuse a layout slot. Leave the default for a single kind of tile.
Giving every item its own type prevents reuse across IDs and can retain a
slot for each visited item. The [reuse test](src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicReuseTest.kt)
checks three recurring types through scrolling, reversals and distant
jumps, then removes the host and checks that its tile effects are disposed.

## Compose content in a recycled row

The [pooled row test](src/androidTest/java/mobi/parchment/compose/PooledComposeRowTest.kt) uses the optional `parchment-recyclerview` bridge. Only the example’s device tests depend on it.

Parchment can measure a new row before attaching it. Even the list passed to `getView` as `parent` can still be detached. With Compose UI 1.13.1, create a `ComposeViewContext` from an attached view on the same screen and pass it to the screen’s adapter. Put the `ComposeView` inside a `PooledRowLayout`, set its content and call `createComposition(host)` with that context before the first measurement.

Update the content on every bind and key item-specific state with `remember(itemId)`. Keep the default pooling strategy so a composition survives reuse. Removing the child or releasing the row disposes the composition.

The test lays out the shelf before attachment, attaches it and scrolls through six cards. It disables the item cache and prefetch to force reuse, checks the last card’s remembered ID and verifies that removing the adapter disposes every composition.

With prefetch enabled, a card can compose and measure before it appears. Scrolling to that card can attach it without another bind. If the card leaves the bound cache before use, its composition can remain in the pool until the adapter is removed. The [prefetch fixture](src/androidTest/java/mobi/parchment/widget/adapterview/PrefetchShelf.kt) runs the native frame callback with a controlled recycler clock. A busy frame on a real device can skip prefetch.
