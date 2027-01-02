# Using Parchment

The examples use Parchment views and a standard Android adapter. This guide follows the source on `main`. See the [release notes](../CHANGELOG.md) for the changes available in each published version.

## Long screenshots

On Android 12 and newer, the system screenshot tool can request successive images from a finite vertical Parchment collection. Each image covers the visible scrolling area inside the view’s padding. Capture stops at either end and restores the original reading position when the session ends. Horizontal shelves, circular collections and passive parallax backgrounds decline capture so Android can choose another target in the window.

Use Android’s `android:scrollCaptureHint="exclude"` to exclude a collection, or install your own `ScrollCaptureCallback` on the view when a screen needs different rendering. [Android scroll capture](https://developer.android.com/reference/android/view/ScrollCaptureCallback)

## Paired parallax

`mobi.parchment.widget.adapterview.ParallaxView` hosts two Parchment collections. Add the background first and the foreground second. Both scroll on the same axis and each owns its adapter. Keep a portion of the foreground transparent so the background can show through. The following vertical gallery uses a list of chapter cards to move a patterned background.

```xml
<mobi.parchment.widget.adapterview.ParallaxView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/gallery"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
        android:id="@+id/artwork"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        p:parchment_orientation="vertical" />

    <mobi.parchment.widget.adapterview.listview.ListView
        android:id="@+id/chapters"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        p:parchment_orientation="vertical"
        p:parchment_snapToPosition="true"
        p:parchment_snapPosition="center" />
</mobi.parchment.widget.adapterview.ParallaxView>
```

Configure the pattern and set each adapter just as for a standalone collection. The foreground owns gestures, nested scrolling, paging, focus, selection and accessibility actions. The background is decorative. Put essential descriptions and actions in the foreground. All nine ordered combinations of `ListView`, `GridView` and `GridPatternView` use the same pairing rule. A scene is a list item, one grid row or column, or one occurrence of a pattern group. Two chapter cards can pair with six artwork tiles when the artwork forms two groups of three.

On the development branch, rows in a background `ListView` inherit that list’s [reading direction](#horizontal-reading-direction) as they come into view. A background illustration can keep an explicit direction while the foreground follows the language of the app. Use relative padding for artwork that should move with the reading direction. If content wraps, make sure it reports the same size for a given direction before and after attachment. The host may measure an offscreen row to work out which part of it is visible.

In a background `GridView`, a row or column is one scene. Its tallest or widest card sets the distance to the next scene. The host clips each card separately, so a short card can leave the window while its neighbor remains visible. Cards inherit the background grid’s direction, including when they return after a language change. If a card always needs a particular direction, set it when binding the card so the host can measure the scene before it appears.

The default pairs equal numbers of logical scenes in order. Neighboring background scenes appear wherever they fit. An oversized foreground scene pans through the available interior of its paired background. A background that fits stays aligned during that interior travel. With a finite background the viewport stops at its content edges. With circular foreground scrolling, background scenes wrap across the seam. Identical scene geometry moves at the same rate in both planes. Different extents set the local speed required to reach the next pair.

To show a single background scene, configure the host in Java. At the midpoint between two scenes, it switches to the later scene in sequence order. A short scene reveals the host background around it. System-disabled animations or `gallery.setMotionEnabled(false)` select a static pose within each scene and a discrete handoff. Re-enabling motion resolves the current foreground position.

```java
final ParallaxView gallery = findViewById(R.id.gallery);
gallery.setOptions(new ParallaxOptions.Builder()
        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
        .build());
```

For independently changing datasets, supply a `ParallaxSceneMap`. Its two arrays pair foreground scene keys with background scene keys. Each adapter must expose stable IDs. A band's or group's key is the stable ID of its first adapter item. Consecutive foreground scenes paired with the same background form one chapter. For adapters with positional identity, `ParallaxSceneMap.byPosition(new int[] {0, 0, 1})` explicitly pairs three foreground scenes to two backgrounds. Replace the positional map when an edit changes that correspondence. An unresolved pair shows the host's stage color.

`ParallaxOptions.Builder` also sets the reading line, finite edge behavior, short-strip gravity, circular seam behavior, oversized-scene traversal, interpolation curve and handoff fraction. A forward continuous strip requires ordered landmarks. For sparsely mapped variable-size rows, provide exact extents or choose `Fallback.MEASURE` to allow measuring the intervening cells. That traversal can bind many rows on the UI thread. The default uses local geometry and available indexes. [List extent providers](#lists-with-known-variable-row-sizes)

| Situation | Default on screen | Configuration |
| --- | --- | --- |
| A background scene is narrower or shorter than its viewport | Its neighbors can appear across their normal gaps. A whole strip that fits is centered as a unit. | Use `ONE_SCENE` for stage fill around the active scene. Use `underfill` to place a short strip at the start or end. |
| Both paired scenes are larger than their viewports | Scrolling from the foreground scene’s leading edge to its trailing edge pans through the available background interior. | `interior(LANDMARK)` uses a single aligned pose for each scene. |
| The foreground snaps or free-scrolls | Corresponding scenes meet at the foreground snap line. Free scrolling and `onScreen` use the center reading line. | `alignment(START)`, `CENTER` or `END` sets the visual reading line. |
| A finite edge prevents perfect alignment | Background motion stops at the content boundary. | `edges(GUTTERS)` allows outside space. `ENDS_TOGETHER` pairs the reachable endpoints. |
| The foreground loops past its last scene | The background transitions across its own seam. Each background cell has one recycled occurrence. | `seam(CUT)` switches a finite background at handoff. `HOLD` retains the outgoing pose until the next entry. |
| The adapters update independently | An ordinal count mismatch leaves the stage empty. With a stable-key map, missing correspondences leave the affected intervals empty. | Use unique stable IDs for editable chapters. Use a positional map for snapshots whose ordering you control. |

For example, two product bands can share a cover print and the third band can introduce a new print. The mapper takes the stable ID of the first product in each band and the stable ID of the print it drives.

```java
final ParallaxSceneMap chapters = new ParallaxSceneMap(
        new long[] {101L, 201L, 301L}, new long[] {14L, 14L, 27L});
gallery.setOptions(new ParallaxOptions.Builder().sceneMap(chapters).build());
```

A keyed map requires stable IDs on both adapters. Duplicate keys, opposite scroll axes and conflicting landmarks raise configuration errors. A temporarily absent key or unavailable exact distance displays stage fill until a later layout can resolve it.

**Passive background prefetch and working ranges.** Passive `ParallaxView` backgrounds perform no speculative prefetch by default so static backdrops incur zero extra work. Opt in by calling `background.setItemPrefetchEnabled(true)` (and optionally `background.setItemViewCacheSize(n)`): while the native foreground drags or flings under normal motion and non-`SEVERE` thermal load, `ParallaxStage` peeks upcoming background scenes along the foreground's predicted path and landing zone, runs background preparation through the shared post-traversal deadline scheduler, and keeps prefetched scenes bound across extent probes so scene handoff hits the bound cache with zero creates or binds. You can also register `background.observeWorkingRange(listener)` to preload decorative scene assets ahead of handoff; speculative background work is automatically suspended under reduced motion or `SEVERE` thermal pressure.

**Hardware background plane (API 34+).** `ParallaxView` and `RecyclerParallaxView` render their passive background on the normal app `Canvas` by default (`isHardwareBackgroundPlaneEnabled() == false`). Call `setHardwareBackgroundPlaneEnabled(true)` to opt into Android 14 (API 34)+ Hardware Composer (HWC) background plane offloading, and query `isHardwareBackgroundPlaneActive()` to observe whether the hardware plane is currently active. When enabled on API 34+ while attached, the stage attaches an internal Z-below `SurfaceView` host (`z = -2` behind the app window, compatible with opaque activity themes without changing `Window.setFormat`, allocating zero `BLASTBufferQueue` buffers, and remaining inert with zero buffers during Canvas fallback). When all dynamic eligibility checks pass, it renders an overscanned background into double-buffered `HardwareBuffer` targets via `HardwareBufferRenderer` and `SyncFence` and activates punch-hole presentation with atomic `setPosition` / `setCrop` `SurfaceControl.Transaction` updates via `AttachedSurfaceControl.applyTransactionOnDraw` so scroll frames inside the overscan window execute on the display processor (DPU) with zero GPU background redraw. At most 2 hardware background planes may be active per process; the stage automatically falls back to Canvas drawing with idempotent native teardown on API `< 34`, non-opaque backdrops, view transforms or clipping, `SEVERE` thermal load, reduced motion, `SurfaceView`/`TextureView`/`WebView` descendants, or software canvases.

### AndroidX foreground

The optional `parchment-recyclerview` artifact supplies `mobi.parchment.widget.adapterview.RecyclerParallaxView`. Add a native Parchment collection as the background and an AndroidX RecyclerView with a finite `PatternLayoutManager` on the same axis as the foreground. The foreground keeps its adapter, holders, scrolling, touch, keyboard focus and accessibility actions. Give it a view ID for normal RecyclerView state restoration.

```java
final RecyclerParallaxView stage = findViewById(R.id.recycler_gallery);
foreground.setLayoutManager(patternLayoutManager);
foreground.setAdapter(notes);
background.setAdapter(prints);
stage.setPlanes(background, foreground);
stage.setOptions(new ParallaxOptions.Builder()
        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
        .alignment(ParallaxOptions.Alignment.START)
        .sceneMap(new ParallaxSceneMap(noteIds, matchingPrintIds))
        .build());
```

For keyed pairing, enable stable IDs on both adapters. Each key is the ID of the first item in its pattern group, band or list row. The parallel arrays match independent adapter orders. In Tidal atlas, **Shoreline field log** opens at Red Wharf, the fourth print in the catalog. The foreground button opens that print’s observation and field marks. Activity recreation restores the RecyclerView’s position and the stage derives the corresponding print again.

The bridge projects from a committed layout in an attached window. `PatternSnapHelper` registers at the padded start. The default for free scrolling is center alignment. Set an explicit alignment when using a custom snap policy. Passing null to `setPlanes` removes that plane. Switching the foreground to an unsupported layout manager leaves the foreground usable and suspends background projection until a compatible layout commits.

## Check multiple rows

A native collection can keep a set of checked stable model IDs alongside keyboard focus and its primary selected item. Supply an adapter with unique, stable IDs and opt in with `view.setMultiSelectEnabled(true)`. The host sets `state_activated` on checked row roots so an ordinary state-list drawable can show the selection. The application's item-click listener still receives the click.

| Input | Result |
| --- | --- |
| Activate a row or press Ctrl+Space on the focused row | Toggle that row. |
| Shift+arrow | Extend or shrink a range as keyboard focus moves to the physical neighbor. The range contains enabled items between its endpoints in adapter order. |
| Ctrl+Shift+arrow | Extend a range while keeping the previous checked set. |
| Ctrl+arrow | Move the keyboard cursor and retain checked rows. |
| Ctrl+A or Escape | Check every enabled row, or clear all checks. |
| Shift+click | Select a range from the last toggled row. |
| Accessibility select or clear selection | Change that row's checked state. Move and swipe actions remain available. |

Call `setItemChecked(position, checked)` to update a row, `clearChoices()` to clear the set, and `getCheckedItemIds()` for a snapshot. A listener registered through `setOnCheckedItemsChangedListener` receives membership changes. Reorders keep the checked model IDs, removal drops the missing ID, and a view with an Android view ID restores the checked set during recreation. Plain arrow navigation moves focus while preserving existing checks. Within a focused text editor, Android handles text-selection shortcuts.

For drag-to-select gestures, give the grid or list an adapter with stable IDs. Attaching the controller enables multi-selection on the host. Pass the listener directly, or use `null` if you only need the host’s selection state.

```java
final DragRangeSelectController lasso =
        DragRangeSelectController.attach(grid, rangeListener);
```

Long-pressing an item (or calling `startSelection(anchorPosition)` followed by `updateSelection(currentPosition)` and `endSelection()`) captures a pre-lasso snapshot, applies the inverted anchor state across every enabled item in `[min(anchor, current)..max(anchor, current)]`, restores items outside the active range to their pre-lasso states, and proximity-ramps edge auto-scrolling when the pointer approaches either viewport boundary. Query `isActive()`, `getAnchorPosition()`, and `getCurrentPosition()` during a gesture, and call `lasso.close()` when the screen ends.

If the adapter starts null or empty during recreation, Parchment waits for the first nonempty snapshot and matches each saved check by stable ID, including when rows arrive through `notifyItemRangeInserted`, `AsyncListAdapter.submitList`, `notifyDataSetChanged`, or a replacement stable-ID adapter. That first nonempty snapshot defines which saved IDs still exist, and a later page cannot revive a missing check; for paged data, keep selections that span unloaded pages in your own model. When an initial load finishes with an empty result, call `clearChoices()` to cancel pending restoration; calling `setMultiSelectEnabled(false)` also cancels pending restoration, clears checks, and resets collection accessibility state. Replacing an already-restored adapter reconciles by stable ID or clears checks when the replacement is empty or null, while installing an adapter without stable IDs throws `IllegalArgumentException` without changing the current adapter or selection. When Parchment scans an unindexed adapter by stable ID during restoration or a full refresh that relocates a checked row, repeating a checked stable ID throws `IllegalArgumentException` without corrupting pending restoration or the current selection; submitting duplicate stable IDs to `AsyncListAdapter` throws `IllegalArgumentException` on the main thread without replacing the published snapshot.

### Saving large selections

A view saves up to 1,024 checked IDs directly. Larger sets fit when their selection order forms at most 512 runs of consecutive IDs, ascending or descending, with at most 1,000,000 IDs in total. This bounds the encoded keys to 8 KiB per view, plus the state headers. Inserting an unrelated row during recreation never selects it just because it falls between two previously checked positions.

For large or sparse selections, persist the checked IDs in your app's dataset model as the membership changes. Keep the model keyed to the account and collection. Avoid copying a large array into a saved-state bundle or writing to disk on the UI thread. If the complete set cannot fit, the view saves a request for the model's selection and preserves its layout, scroll offset, primary selection, and selection mode. It does not save a partial selection.

After the hierarchy is restored, check `isCheckedItemRestoreRequired()` on the main thread. If true, load the matching model's selection. Recheck the flag and the identity of the collection when loading finishes, then call `restoreCheckedItemIds(long[])` on the main thread. The call reads the supplied array once, keeps the first occurrence of each ID, clears the restore request, and uses the same first-snapshot rules as a small selection. Only missing IDs cause a membership notification during restoration. Call `clearChoices()` to discard the request; making a new user choice or calling `setMultiSelectEnabled(false)` also cancels it. Replacing the adapter for a different dataset or account does not automatically clear `isCheckedItemRestoreRequired()`, so call `clearChoices()` or `setMultiSelectEnabled(false)` when switching collections or accounts.

## Adapter updates and reuse

The native list, regular grid, pattern grid, masonry grid, justified grid and masked carousel accept an Android `Adapter`. The [AndroidX bridge](../recyclerview/README.md) uses a `RecyclerView.Adapter`. Applications that update individual rows, publish list snapshots, or combine adapter sections can use the [adapter update API](ADAPTER_UPDATES.md).

`setItemViewCacheSize(n)` keeps up to `n` detached rows bound to their positions using scan-resistant, direction-aware eviction so short reversals, approaching siblings, jump targets, and frequently revisited rows stay warm while fast-fling scans churn separately. The default is zero. Ordinary recycled views still reach `Adapter.getView` as `convertView`. Use `swapAdapter(adapter, true)` instead of `setAdapter(adapter)` when replacing an adapter with another that shares the exact same view type count and view hierarchies so compatible detached scrap views are retained across the swap. Report range edits or submit immutable snapshots so the cache can follow unchanged items across moves, insertions and removals. A full data-set notification invalidates every cached binding.

`setItemPrefetchEnabled(true)` reserves at least one bound slot and lets the UI thread prepare upcoming rows after traversal against a render-margin-calibrated frame deadline (`FrameTimeline` deadline on API 33+ or the display interval, minus a 1 ms margin clamped to one quarter of the interval on high-refresh displays). Moving views on the same UI thread take turns getting the first opportunity when the available time is short. During flings, Parchment queries its physics trajectory directly to prioritize the landing zone, skip uncatchable blur-past rows, and protect landing-zone bindings inside the bound cache. The default is off. Use `setItemPrefetchCount(2)` to let the built-in patterned viewport consider a second entering tile under the same deadline and cache budget. The boolean setter continues to select one candidate. Profile both settings with the application's rows.

**Staged row preparation.** Adapters with heavy view inflation or off-UI data preparation can implement `TypedViewFactory` or `StagedAdapter` (splitting `createView`, `bindView`, and optional background `prepareItem` / `bindView(position, view, parent, prepared)` work; `SectionAdapter` delegates staged calls to eligible children automatically). When a frame's remaining time is tight (for example at 120 Hz), Parchment pauses cleanly between stages (`S0` worker data prep, `S1` create, `S2` bind, `S3` measure, and opt-in API 29+ `S4` display-list warmup) and resumes on the following frame, or picks up any completed partial stage seamlessly if the row enters the viewport early.

**Background pool warming.** Use `AsyncPoolWarmer` (an `AutoCloseable` helper) to pre-inflate `TypedViewFactory` row views on a background thread and deposit them into a host collection's local scrap pool (`warmer.warm(collection, viewType, count)`) or a `SharedRowPool` (`warmer.warm(sharedPool, factory, viewType, count)`). Warmed views are verified against the host's adapter swap generation before admission so stale inflations after an adapter replacement are released safely instead of polluting the new pool. Close the warmer when its owning screen or lifecycle ends to cancel pending inflations.

**Compiled view factories (build-time XML codegen).** To eliminate `LayoutInflater` XML parsing and reflection overhead on hot `S1` creation and `AsyncPoolWarmer` paths with zero added runtime dependencies, apply the optional pure-Java 17 `mobi.parchment.layout-compiler` Gradle plugin — either from Maven Central via `id("mobi.parchment.layout-compiler")` with `mavenCentral()` in `pluginManagement.repositories` (published as `mobi.parchment:parchment-layout-compiler` and Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`; see the [layout-compiler README](../layout-compiler/README.md)) or from a source checkout via `includeBuild("layout-compiler")` — and register target layouts in `parchmentLayoutCompiler` (`packageName.set(...)` and `layout("layout_name", "FactoryClassName")`). An AGP 9 `@CacheableTask` wired through `variant.sources.java.addGeneratedSourceDirectory` parses each layout XML using XXE-hardened SAX and emits an API 21+ `TypedViewFactory` Java class (`public static final ... INSTANCE`, public no-arg constructor, and `parent == null` safety) covering 15 built-in containers and widgets plus custom subclasses, runtime `?attr/...` theme attribute resolution, static `<include>` and `<merge>` inlining, configuration-qualified `res/layout-<qualifiers>/` override detection, and AOSP fractional-density rounding parity (`android:textSize`, `android:lineSpacingExtra`, and `style`/`textAppearance`/`@null` precedence). Strict compilation is enabled by default so unsupported XML constructs or qualified overrides fail fast at build time; opt into `fallbackToLayoutInflater` to emit a `LayoutInflater` fallback behind the same `TypedViewFactory` contract when a layout uses unsupported features or qualified overrides. The sample app compiles 15 layouts — including `RecyclingCardFactory` (with a live toggle in **Row recycling**), `ArchivePrintRowFactory` (**Archive prints**), `PrintSelectionTileFactory` (**Print selection**), `DispatchReportFactory` (**Coastal dispatches**), `CoastalCarouselPrintFactory` (**Coastal carousel**), `CoastalShelfPrintFactory` (**Coastal shelves**), `SpatialGalleryCardFactory` (**Spatial 3D gallery**), `EditorialChapterHeaderFactory` / `EditorialArticleRowFactory` / `EditorialSurveyRowFactory` (**Editorial issue & 1M survey**), and `CinemaClipRowFactory` (**Shoreline cinema**).

**Bundled ART baseline profiles and embedded Android Lint checks.** In the 3.2.0 source preview, `:library`, `:recyclerview`, `:parchment-compose`, `:parchment-compose-native` and `:parchment-coroutines` each package `baseline-prof.txt`. The core profile covers layout, scroll physics, caching, prefetch and row recycling. See the [archive checks](COMPATIBILITY_MATRIX.md#archive-checks-in-the-source-preview) for packaging details.

These five AARs and `:adpf` embed [eight Android Lint checks](../lint/README.md#detector-catalog) through `lintPublish`. Run `./gradlew lint` in the consuming app to catch unremembered Compose adapters or states, constant shelf IDs, mutated `GridPatternItemDefinition` inputs, unclosed `AdpfWorkloadHintSink` instances, duplicate host controllers, missing stable keys and `blocksDescendants` on Leanback TV hosts.

**Concentric working ranges.** Configure predictive range radii with `setWorkingRangeSpec(WorkingRangeSpec)` (and inspect the active configuration with `getWorkingRangeSpec()`; defaults: `2.5` leading `PRELOAD` screens, `1.0` leading `DISPLAY` screen, `0.4` `TRAILING` screens, `displayListWarmupEnabled = false`, and `maxConcurrentPreparations = 6`) and subscribe with `observeWorkingRange(OnWorkingRangeListener)` across `ListView`, `GridView`, `GridPatternView`, `MasonryGridView`, `JustifiedGridView`, and `MaskedCarouselView`. Listeners receive immutable `WorkingRangeSnapshot` updates (including visible, display, preload, trailing, and fling landing-zone ranges) plus `onItemEnteredRange` / `onItemExitedRange` callbacks per `WorkingRangeTier` only when bounds actually change. Under `MODERATE` thermal pressure, speculative ranges clamp automatically and `S4` display-list warmup disables; under `SEVERE` pressure, speculative ranges clear and pending prepared jobs cancel until the device cools. Close the returned `WorkingRangeSubscription` when stopping observation.

**Fling layer caching (API 29+).** Native collections default to direct child `View` drawing (`isFlingLayerCachingEnabled() == false`). Call `setFlingLayerCachingEnabled(true)` to opt into ephemeral API 29+ `RenderNode` compositing layers for complex static rows during fast flings (inspectable via `getCachedFlingLayerCount()`). Caching requires `getClipChildren() == true`, activates only while flinging at or above `600 dp/s`, stays active down to `250 dp/s`, caps live layers at 24, and automatically falls back to direct `View` drawing for software canvases, pinned sticky headings, `MaskedCarouselView` windows, interactive or surface descendants (`EditText`, `SurfaceView`/`VideoView`, `TextureView`, `WebView`, `ProgressBar`), software- or hardware-layered rows, `BlurEffects.apply()`-blurred or transformed/alpha/elevated/clipped/oversized children (including API 29+ `transitionAlpha` and `animationMatrix`), and rows that invalidate twice in the same fling. Because Android's `View` exposes no public getter for an arbitrary external root-level `RenderEffect`, keep fling layer caching disabled when calling `View.setRenderEffect(...)` directly on row roots outside `BlurEffects` (effects attached to inner child views inside a row are preserved). All cached display lists are discarded immediately—leaving zero persistent VRAM—on fling exit, touch-down, `stopScroll()`, non-movement full layout passes, view or window visibility loss, disabling the view, `LAYER_TYPE_SOFTWARE`, `SEVERE` thermal load, reduced motion (`ANIMATOR_DURATION_SCALE == 0`), adapter or data-set updates, child recycling, detach, or disable. On API 21–28, enabling is a safe no-op.

### Row resources

A root view returned by any adapter can implement `mobi.parchment.widget.adapterview.RowLifecycle`. Both callbacks run on the UI thread. In `onRowUnbound()`, cancel work tied to the previous item, such as a thumbnail request. An exact cached row keeps that request across a scroll reversal. A row entering typed scrap receives the callback before an adapter can bind its next item.

In `onRowReleased()`, dispose resources owned by the view itself. Parchment releases these rows on final eviction, adapter replacement and host detachment. A disappearing row keeps its resources until its removal animation releases it.

On the development branch, a list and a masked carousel with the same `Context` instance can share a `SharedRowPool` for interchangeable cards created by ordinary adapters. Return the same pool from `SharedRowPoolProvider.getSharedRowPool` only for compatible layouts. The adapter receives the detached card. The carousel owns the clipping window and applies its own selection. A card supplied through `AsyncPoolWarmer` can enter a preview the same way. Keep the pool open while either host needs it and close it when the screen is destroyed.

A staged adapter creates and binds the same card you would return from `getView`. Keep its layout at full size. For example, a 48 px preview may show the middle of a 242 px photo. As the preview opens, the carousel moves the edges of the crop. The photo keeps its full width. This also applies when prefetch finishes in several frames or a section supplies prepared content.

A Compose screen can embed the native collection with a stateful `AndroidView`. The [working Compose consumer](../examples/compose/README.md) keeps a separate reading position and selection for each shelf and restores them after Activity recreation.

The optional `parchment-recyclerview` artifact provides `mobi.parchment.recyclerview.PooledRowLayout`. Return it as the adapter row with a pooling-aware view, such as a `ComposeView`, inside. The wrapper keeps descendant resources through typed reuse and dispatches AndroidX's subtree release when Parchment relinquishes the row.

Choose the cleanup point according to who owns the resource.

| Row content | Binding and reuse | End of ownership |
| --- | --- | --- |
| Glide thumbnail | In the full binder, load the current item's image into the row's `ImageView`. In `onRowUnbound()`, call `requests.clear(imageView)` on that target. A fresh bind supplies the new item's source and placeholder. | Glide can return the cleared target's resources to its pool. The sample also checks whether a temporarily detached image has reattached before clearing its target. [Glide targets](https://bumptech.github.io/glide/doc/targets.html) · [CoastImage](../sample/src/main/java/mobi/parchment/ui/widget/CoastImage.java) |
| Media3 video | For a screen-owned player, attach it to the active item's `PlayerView`. On unbind, detach it with `playerView.setPlayer(null)` and remove listeners that capture the old item. Use `PlayerView.switchTargetView` when moving playback directly between two visible rows. | The screen or playback service releases the player when its playback session ends. If a row creates and owns its own player, release that player in `onRowReleased()`. Apply the app's visibility policy separately, since a bound row can be offscreen. [PlayerView](https://developer.android.com/reference/androidx/media3/ui/PlayerView) · [Player release](https://developer.android.com/media/media3/exoplayer/hello-world#release_the_player) |
| Compose content | Return a `PooledRowLayout` containing the `ComposeView`. Parchment may measure a detached row. [Create the composition from an attached host](../examples/compose/README.md#compose-content-in-a-recycled-row) before that first measurement. Update the model on every full bind and key remembered state by stable item ID. | The default pooling-aware composition strategy handles disposal when the wrapper releases its descendants. A child removed from the wrapper also receives a release. [Compose in Views](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/compose-in-views) · [PooledRowLayout](../recyclerview/src/main/java/mobi/parchment/recyclerview/PooledRowLayout.java) |

## XML

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:parchment="http://schemas.android.com/apk/res-auto"
    android:id="@+id/horizontal_list_view"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_orientation="horizontal"
    parchment:parchment_cellSpacing="10dp"
    parchment:parchment_snapPosition="center"
    parchment:parchment_snapToPosition="true"
    parchment:parchment_isCircularScroll="false"
    parchment:parchment_isViewPager="false"
    parchment:parchment_viewPagerInterval="viewport" />
```

Scrollbars follow standard Android `View` configuration: enable them with `android:scrollbars="vertical"` or `"horizontal"` in XML, or with `setVerticalScrollBarEnabled(true)` / `setHorizontalScrollBarEnabled(true)` at runtime.

## Sizing

`match_parent` and a fixed size behave as on any view. `wrap_content` wraps
across the scroll axis only: a horizontal `ListView` is as tall as its tallest
cell and a vertical one as wide as its widest; a `GridView` wraps to its
tallest column or widest row, the spacing between the views of the group
included; `android:padding*` is added, and under a parent that offers a bound
the result never exceeds it. Along the scroll axis `wrap_content` still fills
the parent, because wrapping there would mean measuring every item in the
adapter. `GridPatternView` sizes its cells from the view (`parchment_ratio`
and the pattern), so it has nothing to wrap to and fills the parent on both
axes whatever it is asked for. `MasonryGridView` and `JustifiedGridView` also take the width offered
by the parent: masonry columns determine each photo’s height, and justified rows
determine each photo’s width. `MaskedCarouselView` likewise fills the width and
height offered by the parent, sizing cards from its preset and preferred width.

The wrapped size comes from the cells present when the view is measured: the
cells already laid out, or, before the first layout, the cells that fill the
viewport from the start position, obtained through the recycler and handed
back to it. When a layout then draws a cell larger than that — one scrolled
into view, or one the layout places before the start position after a
rotation — the view asks for one more layout and grows to it on the next
measure, so a scroll through cells of varying size across the scroll axis
resizes the view as they come in; it grows on its own, but shrinks only on the
next measure something else asks for, a data set change or a parent
re-layout, so it keeps its size after the larger cell scrolls out. Cells of
varying size across the scroll axis are therefore better served by a fixed `layout_height` (or `layout_width`).

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    parchment:parchment_orientation="horizontal" />
```

A list adapter with a uniform row size can implement
`mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider`. Return the
measured scroll-axis size in pixels from `getFixedItemExtent(viewport, vertical)`,
excluding cell spacing. The list can then calculate the destination of a large
pixel move directly. Use the current viewport and configuration if the size
depends on them. Return zero for variable or unknown sizes to use measured fill.

A list with variable sizes can also use an existing application index. Implement
`ItemExtentProvider.getItemExtentPrefix(exclusiveEnd, viewport, vertical)` to
return the sum of the preceding row sizes. The host adds its own spacing. The
method should query an existing summary and return −1 when unavailable. Change
the extent generation if that summary changes. The viewport checks the sizes
of measured rows, patching sparse disagreements in place via a residual-delta
B+ SumTree with bounded re-seek instead of replaying skipped rows. It falls back
to measured scrolling on a missing, out-of-bounds, non-monotonic, or repeatedly
contradictory prefix. On finite lists, after such a fallback, the host retains
up to 2,048 contiguous measured row steps so subsequent disjoint jumps within
that measured span skip rebinding until the generation, viewport environment, or
adapter changes.

A `GridPatternView` derives its pixel index from the admitted definitions and
the current breadth. Its groups keep their full logical bounds while individual
tiles are attached as they intersect the viewport. A selected tile in a drawn
group and tiles carrying keyboard or accessibility focus can also stay attached.
An attached tile whose transformed bounds still intersect the viewport keeps
drawing. A legacy Android view animation can finish while its group remains in
the layout.

## Dividers

`parchment_divider` paints a drawable or a colour on every edge internal to
the content and on none at the content's outer boundary. It applies to
`ListView`, `GridView` and `GridPatternView`; `MasonryGridView`,
`JustifiedGridView` and `MaskedCarouselView` do not parse divider attributes or
draw cell dividers — use `parchment_cellSpacing` for gaps between their tiles
or cards. Each drawn item is asked about its trailing edge along each axis:
where another item lies across the gap, a divider is painted in that gap,
spanning exactly the run the two items share along the other axis. An item with
no neighbour on a side is at the boundary and gets nothing, so nothing is ever
painted before the first cell, after the last, or down the outside of the
content.

In a `ListView` a cell is one view and there is one axis, so that is one
divider between each pair of items and one fewer divider than there are cells
on screen. In `GridView` and `GridPatternView` a cell is a whole group, so
dividers fall both between the groups and between the items stacked inside
one: scrolling vertically, a line between the rows and a line between the
columns. Because a divider spans only what the two items it separates share,
a `GridPatternView` pattern of mixed spans is divided correctly without rows
or columns having to exist: an item that abuts two stacked ones is divided
from each of them over its own share of the edge. Every shared edge is
painted once.

The divider is decoration and takes no space of its own: it is centred in
the `parchment_cellSpacing` gap between the two items, so the gap is what
you size to make room for it. A divider thicker than the spacing overflows
evenly onto both items and is painted over them, which is also what makes
one visible when the spacing is zero. Two items that overlap, as a negative
`parchment_cellSpacing` lays them, have no gap between them and get no
divider. Where two gaps cross — the corner at which a gap between rows meets
a gap between columns — no item lies on either side of either gap, so the
crossing is left unpainted.

A divider follows the items it separates rather than the view's padding: it
begins and ends where they do, so it is inside `android:padding*` exactly when
the items are. `android:clipToPadding` decides whether a cell is clipped at the
padding; either way it never reaches the divider.

`parchment_dividerSize` gives the thickness along the scroll axis. Leave it
out and the drawable's intrinsic size along that axis is used instead — but
a colour has no intrinsic size, so a colour divider with no
`parchment_dividerSize` paints nothing, the same as the platform `ListView`.
A `parchment_dividerSize` of zero or less paints nothing either; that is not
the same as leaving the attribute out, which is what asks for the intrinsic
size.

The drawable is drawn as it is given: its state is not tracked and an
`AnimationDrawable` will not animate, again as with the platform `ListView`.

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:parchment="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_cellSpacing="8dp"
    parchment:parchment_divider="#33000000"
    parchment:parchment_dividerSize="1dp" />
```

## Java

```java
final ListView<BaseAdapter> listView = findViewById(R.id.horizontal_list_view);
listView.setAdapter(adapter);
```

`GridPatternView` takes its pattern in code. Each `GridPatternItemDefinition`
is `(top, left, height, width)` in grid cells, and one whose height or width is
below one or whose top or left is below zero is ignored, as is a `null` one;
every group you add repeats in sequence across the adapter, a group with no
items or a `null` list is ignored, and a group is read when you add it, so
changing the list or its items afterwards changes nothing:

```java
final GridPatternView<BaseAdapter> view = findViewById(R.id.parchment_view);
final List<GridPatternItemDefinition> hero = new ArrayList<>();
hero.add(new GridPatternItemDefinition(0, 0, 4, 4));
hero.add(new GridPatternItemDefinition(4, 0, 2, 2));
hero.add(new GridPatternItemDefinition(4, 2, 2, 2));
view.addGridPatternGroupDefinition(hero);
view.setAdapter(adapter);
```

Calling `clear()` after a pattern has been drawn removes its groups. The next
layout uses a single full-width item per row for vertical scrolling or a single
full-height item per column for horizontal scrolling.

Blank rows and columns before the first item occupy space in the group. If
the viewport has fewer pixels across than the pattern needs for whole units
and gaps, item edges share those pixels in proportion to their grid positions.
A unit along the scrolling direction takes at least one pixel. Rows and columns
must fit in an `int`, including the item's span. Parchment skips an item whose
bottom or right edge exceeds that grid limit.

### Restarting a mosaic at chapter boundaries

Every group normally repeats across the whole adapter. A gallery can give
each chapter the same opening composition with `setPatternChapterStarts`.
For example, if Autumn has four prints, Winter starts at adapter position 4.

```java
view.setPatternChapterStarts(4);
view.setAdapter(prints);

// Insert a new print at the end of Autumn on the UI thread.
prints.insertAutumnPrint(4, newPrint);
view.setPatternChapterStarts(5);
prints.notifyItemRangeInserted(4, 1);
```

Here `insertAutumnPrint` edits the app's backing data. Publish the new starts
before notifying observers. Winter's opening print moves to position 5 and
keeps the first tile of the first group. A chapter ending partway through a
group takes up the space through its last occupied tile edge, including any
authored gaps before that edge. The configured spacing separates the chapters.
The same rules apply when scrolling horizontally. If the edit also needs to
scroll to a chapter, call `smoothScrollToPosition` after the next layout,
when the regrouped tiles are available. The sample registers a one-time
global layout listener for that purpose.

Pass all chapter starts together in strictly increasing adapter order. Position
zero is implicit and may be supplied once. Parchment copies the positions.
A start at or beyond the current item count takes effect when items arrive.
Calling `setPatternChapterStarts()` or passing zero alone restores the continuous
sequence. Supply the same configuration when creating a replacement view. The
[RecyclerView bridge](../recyclerview/README.md) accepts the same method.

### Different layouts in one collection

A `GridPatternView` can show an opening list, a regular grid and a mosaic in one scrolling collection. Compose the immediate child adapters with `SectionAdapter`, then call `setSectionLayoutLookup` on the view. The lookup receives the child adapter. Each section starts its layout at its own first item. If a three-item section uses a two-column grid, its third item occupies the first slot in the second row, and the next section starts below that row.

```java
final class GalleryLayouts implements SectionLayoutLookup<Adapter> {
    private final Adapter mHighlights;
    private final SectionLayout mMosaic;
    private final SectionLayout mContacts = SectionLayout.grid(2);

    GalleryLayouts(final Adapter highlights, final GridPatternGroupDefinition group) {
        mHighlights = highlights;
        mMosaic = SectionLayout.mosaic(group);
    }

    @Override
    public SectionLayout layoutFor(final Adapter child) {
        return child == mHighlights ? mMosaic : mContacts;
    }
}

gallery.setSectionLayoutLookup(new GalleryLayouts(highlights, featuredGroup));
gallery.setAdapter(sections);
```

The layout types are in `mobi.parchment.widget.adapterview.gridpatternview`. Use `SectionLayout.rows()` for one item across the available breadth, `grid(lanes)` for regular bands, and `mosaic(groups...)` for an authored sequence that repeats within the section. The view supplies the orientation, tile ratio and spacing. In a horizontal collection the regular bands are columns. Mosaic coordinates retain their declared top and left.

An empty child contributes no space. Insertions and removals adjust section boundaries from the child counts. Nested composites count as one immediate child and a plain adapter forms one section. Return `null` for a child to use the host’s default pattern in that section. Reapply the lookup when changing your mapping independently of the section structure, including after a content-only edit. Clearing it with `setSectionLayoutLookup(null)` restores the host pattern and any configured chapter starts.

The RecyclerView `PatternLayoutManager` accepts the same lookup for children of an AndroidX `ConcatAdapter`. [RecyclerView guide](../recyclerview/README.md)

### Switch layouts while reading

Change the result of `setSectionLayoutLookup` to switch a patterned collection between rows, a grid and a mosaic. Keep the adapter installed. Parchment preserves the working tile’s distance from the padded leading edge when the new content can scroll to that point. It first looks for a visible tile with keyboard focus, then accessibility focus, then selection, and finally the first visible tile. The tile can change breadth or move to another lane. A shorter contact sheet may reach a content edge before recovering the old offset. The native minimum-reveal setting keeps its existing centering behavior when the whole sheet fits in the host.

Use stable IDs for photos that can move during the switch. An explicit pending position request takes precedence. In **Gallery sections**, tap **Use contact sheet** to change all chapters to four columns or **Use chapter layouts** to restore their original shapes. The screen remembers its layout when recreated.

### Pin a section heading

Use `withPinnedHeader(extentPx)` on the section’s layout. The section’s first adapter item becomes its full-width heading in a vertical collection or its full-height leading column in a horizontal collection. The body starts at the first tile of the section’s grid or mosaic.

```java
final int titleHeight = resources.getDimensionPixelSize(R.dimen.gallery_title_height);
final SectionLayout chapter = SectionLayout.grid(2).withPinnedHeader(titleHeight);
```

Return `chapter` from the section lookup. Supply the heading and photos from one adapter, or place a one-item title adapter and the photo adapter inside one child `SectionAdapter`. The RecyclerView host accepts the same policy on an immediate child of a `ConcatAdapter`.

The title stays at the padded leading edge while its section scrolls past. Its own last occupied edge pushes it out, including when the following section has no title. An empty section occupies no space. A section with just a title occupies one heading band. The title keeps its adapter position, view type, focusable controls and click listeners. Accessibility services can identify it as a heading.

Choose the scroll-axis extent in pixels for the current orientation and font size. **Pinned gallery titles** measures its styled button, places it above a two-column chapter and opens the chapter’s field notes when it is pressed. Native circular collections pin the heading for the current occurrence at the seam. Native negative spacing permits overlapping bands and keeps headings at their natural position.

### Give a chapter a header, footer and background

A chapter can use its first item as an in-flow heading and its last item as a full-breadth footer. Supply both as ordinary adapter rows. Their view types, IDs, click listeners and focusable descendants work the same way as those in the body. The **Chapter field guide** shows a title above six prints and a field-note button below them. The chapter background fills the two empty spaces beside its final pair of prints.

```java
final SectionLayout chapter = SectionLayout.grid(4)
        .withHeader(titleHeightPx)
        .withFooter(buttonHeightPx)
        .withDecoration(paper);
```

Return this policy from the section lookup on a native patterned view or a RecyclerView patterned layout manager. Measure each end row in pixels for the current orientation. Each spans the cross axis and the body restarts at its own first slot. An empty chapter occupies no space. In a single-item chapter the header takes precedence when both ends are configured. A footer-only chapter may consist of just its button. Use `withPinnedHeader` to pin the header while retaining the footer.

Implement `SectionDecoration.drawBackground` to draw behind the items or `drawOverlay` to draw above them. The host clips each callback to the visible part of the chapter, including gaps between its items and empty slots in its last band. The gap between chapters belongs to neither. An overlay leaves the visible pinned heading clear. `SectionDrawBounds` supplies a host-pixel rectangle and long content offsets. Invalidate the host to redraw after changing a drawable or paint. Native patterns with overlapping negative cell spacing keep their real headers and footers in flow and draw decorations with nonnegative spacing.

### Navigate by accessibility heading

A patterned collection with `SectionLayout.withHeader` or `withPinnedHeader` offers **Next chapter** and **Previous chapter** in its accessibility actions. The actions follow adapter chapter order and skip empty sections and sections without a header. At each endpoint the host offers only the available direction. On Android 14 and later, a jump sends the real header to the accessibility service as the scroll target. The service can read its label, focus the header and reach its controls. Earlier Android releases announce the header’s accessible description or text. Supply a content description for a heading composed of several controls. A pinned title represents its section once while body tiles scroll past. Native patterned collections and the AndroidX pattern manager use the same index.

Give each header descriptive text or a content description in the adapter. Keep the child button’s action available if the title contains a secondary control. In **Pinned gallery titles**, open **Next chapter** from the collection and activate the reached title to hear that chapter’s field notes.

### Remember an independently scrolling shelf

Use one `mobi.parchment.widget.adapterview.ShelfStateStore` for a screen with nested Parchment collections. Give each shelf a stable key from your data. A vertical Parchment list or a RecyclerView can own the rows. Each row can then reuse its horizontal Parchment view for different shelves.

```java
private final ShelfStateStore shelves = new ShelfStateStore();

void bindRow(final ShelfRow row, final Album album) {
    shelves.bind(album.getId(), row.photos, album.getPhotoAdapter());
}
```

`bind` installs the inner adapter and coalesces adapter installation with state restoration into a single layout pass. Binding the same key and adapter again keeps the live rows. When distinct shelf adapters share the exact same view type count and row hierarchies, pass `true` to the four-argument `shelves.bind(album.getId(), row.photos, album.getPhotoAdapter(), true)` overload (or share a `SharedRowPool` across shelf adapters) to reuse detached inner views without re-inflating them when an outer shelf row is recycled. When a row is reused for another shelf, the new shelf gets its own leading card, offset and selection. Give cards stable item IDs when they can move. Give each focusable control a view ID. The same button ID can appear on several cards because focus is restored within the remembered card. Positional adapters use the saved card position. When another part of the screen already has focus, it keeps focus until the user returns to the shelf. Keyboard entry then requests the remembered control. Calling the inner view’s ordinary `setAdapter` or `swapAdapter` ends its binding to the store.

In a source build, try moving right across the shelf until it scrolls. Press Shift+Tab to move back through the controls. From the first stop in the shelf, Shift+Tab moves to the preceding control outside it. Press Tab to return to the remembered control.

In a `ListView`, Tab and Shift+Tab skip a button if its card or the list clips it completely. Even one visible pixel keeps it in the tab order. If the remembered button scrolls out of view, Tab can return to a visible control on the same card. An explicit `android:nextFocusForward` destination still takes precedence.

When you press Tab or Shift+Tab inside an idle list, it scrolls just enough to show the next control. For example, if you can see only 1 pixel of a 24-pixel button, the list moves 23 pixels if it has room. If the card itself clips the button, scrolling stops once the part inside the card is visible. Returning from outside the list to a remembered button preserves your place. So does a child that takes focus directly while handling Tab. A configured `setFocusAlignment` or a newer scroll request takes precedence.

Save the store with the outer screen. Restore it when building the screen's adapter.

```java
outState.putBundle("albumShelves", shelves.saveState());

// On recreation, before binding the outer rows.
if (savedInstanceState != null) {
    shelves.restoreState(savedInstanceState.getBundle("albumShelves"));
}
```

Call `shelves.forget(albumId)` when the album is permanently removed. Scrolling it offscreen and temporarily hiding it are normal reuse operations. `ShelfStateStore` bounds retained shelf history in least-recently-used order to `ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES` (`1024`) by default so long-running feeds cannot exceed Android’s Binder saved-instance-state budget; construct `new ShelfStateStore(maxSavedEntries)` for a custom positive cap and inspect it with `getMaxSavedEntries()`. The **Coastal shelves** sample lets you open a photo's field note, move to another location and return to the first shelf.

### Collapsible accordion sections

Keyed sections installed in a `SectionAdapter` can expand and collapse in place while emitting exact incremental range deltas (`notifyItemRangeRemoved` and `notifyItemRangeInserted`). Install each collapsible chapter with a unique nonnegative key via `insertSection(index, adapter, sectionKey)`, choose whether collapsing hides the entire section (`SectionAdapter.CollapseMode.HIDE_ALL`, the default) or preserves local row `0` as a tappable header (`SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER`), and toggle state with `setSectionExpanded(sectionKey, expanded)`.

```java
sections.insertSection(0, chapterAdapter, CHAPTER_KEY);
sections.setSectionCollapseMode(CHAPTER_KEY, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);

// Toggle on header tap and persist collapsed keys across recreation.
sections.setSectionExpanded(CHAPTER_KEY, !sections.isSectionExpanded(CHAPTER_KEY));
outState.putBundle("expanded", sections.saveExpandedState());
```

Query `isSectionExpanded(sectionKey)` and `getSectionCollapseMode(sectionKey)` at any time. Sections start expanded (`true`). Call `restoreExpandedState(savedBundle)` after installing the keyed sections to reapply collapsed states across Activity recreation. Switching collapse mode while a section is already collapsed also dispatches an exact range update so item animations and scroll anchoring stay aligned. In **Editorial issue & 1M survey**, tap any chapter header or **Collapse all** / **Expand all** to fold chapters without losing your place.

### Collapsing headers and chrome

Attach a `CollapsingChromeTracker` to any native Parchment collection to drive a collapsing hero banner and hysteretic floating bars from exact 64-bit scroll offsets without per-frame heap allocations. Supply the positive `collapseRangePx` over which `collapseProgress` transitions from `0f` to `1f`, plus nonnegative `hideThresholdPx` and `showThresholdPx` distances governing when `chromeVisible` hides on downward scrolls past offset zero and reappears on upward movement or upon returning to the top.

```java
final CollapsingChromeTracker chrome =
        CollapsingChromeTracker.attach(
                listView, heroHeightPx, hideThresholdPx, showThresholdPx, chromeListener);
chrome.setSnapHeaderToNearestEdge(true);
```

`OnChromeStateChangedListener.onChromeStateChanged(collapseProgress, chromeVisible)` fires only when either value changes. Enable `setSnapHeaderToNearestEdge(true)` (read via `isSnapHeaderToNearestEdge()`) to snap a partially collapsed header to `0f` or `1f` when an active drag or fling settles to `ScrollState.idle`. Read `getCollapseProgress()` and `isChromeVisible()` on demand, call `reset()` when switching datasets, and call `chrome.close()` when the screen is destroyed to unregister the scroll listener. **Editorial issue & 1M survey** pairs this tracker with a collapsing cover banner and a floating **Top** action bar.

### Masonry photo grids

Use `mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView` for a finite vertical gallery. The columns have a fixed count (two by default). Items arrive in adapter order. Each goes in the column with the smallest occupied height, with ties going to the leftmost column. The configured spacing separates columns and consecutive items in the same column.

```xml
<mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:id="@+id/prints"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:padding="16dp"
    p:parchment_numberOfViewsPerCell="2"
    p:parchment_cellSpacing="8dp" />
```

Attach a normal Android adapter with `setAdapter`. Items default to square. For different sizes, implement `MasonryItemAspectRatios` on the adapter and return the photo’s width divided by its height. A ratio of 2 gives a landscape card half as tall as its column is wide. The value must be positive and finite. The layout can ask for a ratio before binding the view, so read existing metadata in this callback.

```java
@Override
public float getItemAspectRatio(final int position) {
    final Photo photo = photos.get(position);
    return (float) photo.width / photo.height;
}
```

Use `setFixedLaneCount(count)` to change the number of columns and `getLaneCount()` to read the configured count. When an item’s aspect ratio changes, notify the adapter of the change so the grid can place the affected items again. If a card includes a caption, the ratio describes the entire card.

During a resize, a tall photo can appear beside the one you were reading.
If you return to the original dimensions and column count, the grid restores
the original photo and crop. Near the end of the album the grid may first
move up to fill the available space. Scrolling or jumping sets a new reading
position. A focused photo takes priority. For edits, the grid follows the
[current visible items](ADAPTER_UPDATES.md).

The first jump to a distant item can read the ratios of every intervening photo. Keep this callback inexpensive. The grid caches placement information for the portion it has reached and binds views for the destination viewport.

### Justified photo rows

Use `mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView` for a vertical photo album. Photos keep their adapter order and original proportions. A completed row has one height, and its photo widths and gaps fill the available space inside the view’s padding. The next row can have a different height or number of photos.

```xml
<mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    p:parchment_targetRowHeight="120dp"
    p:parchment_cellSpacing="8dp" />
```

An adapter can implement `mobi.parchment.widget.adapterview.ItemAspectRatios` and return each card’s width divided by its height from `getItemAspectRatio(position)`. The grid can read this metadata before binding a view. Ordinary adapters get square items. Existing `MasonryItemAspectRatios` adapters also work.

The target row height defaults to 120dp. Use `setTargetRowHeight(heightPx)` to change it at runtime and `getTargetRowHeight()` to read it in pixels. The grid chooses row breaks with deterministic fixed-horizon Knuth-Plass dynamic programming to minimize squared height deviation from the target across upcoming rows without scanning the entire adapter. On an exact cost tie when crossing the target height, it includes the crossing photo. An underfilled final row starts at the leading edge and keeps the target height. RTL galleries start on the right.

For example, 320 px of content can fit a 2:1 landscape and two square photos in a 75 px row. Their widths are 150, 75 and 75 px, with two 10 px gaps. Changing the viewport width can regroup the row. Notify the adapter when an image’s dimensions change so the grid can reconsider the affected row break.

### Masked photo carousels

`MaskedCarouselView` lays out a masked strip of adapter cards in horizontal or vertical orientation across five Material 3 presets. The `HERO` preset leaves a preview of the next card beside one dominant hero card; as you drag, the preview opens to reveal more of the same measured content, and near a finite end the preview shifts to the leading side so the last card opens fully. A single card fills the available viewport extent.

```xml
<mobi.parchment.widget.adapterview.MaskedCarouselView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:p="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="240dp"
    android:padding="16dp"
    p:parchment_carouselPreset="multiBrowse"
    p:parchment_preferredCardWidth="132dp"
    p:parchment_cellSpacing="8dp" />
```

Choose a preset in XML with `parchment_carouselPreset` (`hero`, `multiBrowse`, `centeredHero`, `uncontained`, or `fullScreen`) or in Java with `setPreset(MaskedCarouselView.Preset)` and `getPreset()`:

- `HERO` (default): one large focal card paired with cropped preview cards.
- `MULTI_BROWSE`: fits multiple large cards near `parchment_preferredCardWidth` (`180dp` by default; `setPreferredCardWidth(pixels)` in code) alongside previews, falling back to a single large card in narrow windows.
- `CENTERED_HERO`: frames one centered hero card symmetrically between leading and trailing previews.
- `UNCONTAINED`: uniform preferred-extent cards flowing cleanly off the viewport edge without progressive keyline shrinking.
- `FULL_SCREEN`: one 100% viewport main-axis card at a time with optional `parchment_cellSpacing`.

Call `setVertical(true)` (`isVertical()`) to scroll vertically instead of horizontally, and `setCircularScroll(true)` (`isCircularScroll()`) to opt into infinite wraparound scrolling across any preset. Adjust how inner card content shifts inside cropped windows with `setItemMaskParallaxFactor(factor)` (`0f` pins content to the leading edge, `0.5f` centers the crop by default, and `1f` creates a viewport-anchored parallax reveal; read via `getItemMaskParallaxFactor()`). Enable `setTapToFocusEnabled(true)` (`isTapToFocusEnabled()`) so tapping a cropped non-focal preview card smoothly scrolls it into its focal slot instead of immediately delivering an item click, and enable `setFocalSnapEnabled(true)` (`isFocalSnapEnabled()`) to snap drag releases and flings onto reachable focal offsets. Query `focalOffsetForPosition(position)` and `getCurrentFocalPosition()` to coordinate external UI with the active focal slot.

Supply ordinary adapter views. The carousel measures each card at its full size and clips its visible region inside an internal mask window so text keeps its line layout during drags. Touch, keyboard focus and accessibility bounds follow the exposed region. In horizontal RTL, the initial preview appears on the left, and stable adapter IDs preserve the focused card through resizes or leading insertions. To animate labels or badges as a card expands and contracts, register `setOnCarouselItemMaskListener(OnCarouselItemMaskListener)` (receiving `carousel`, unwrapped `itemView`, `position`, `maskFraction`, `focalFraction`, `exposedExtentPx`, and `fullExtentPx`) or implement `CarouselMaskAware.onCarouselMaskChanged(maskFraction, focalFraction, exposedExtentPx, fullExtentPx)` directly on the card view.

**Page indicators and lifecycle-aware auto-play.** Pair `CarouselIndicatorView` with any `MaskedCarouselView` (or other `AbstractAdapterView`) via `indicator.attachTo(carousel)` and `indicator.detach()` to render allocation-free progress across four styles: `CarouselIndicatorView.Style.WORM` (default), `EXPANDING_PILL`, `SCROLLING_DOTS` (bounded `5..9`-dot sliding window via `setMaxVisibleDots`, scaling to 100,000+ items and circular wrapping in `O(1)` draw calls), and `SEGMENTED_BAR` (filled per slide via `setSegmentProgress`). Customize colors and geometry with `setActiveColor`, `setInactiveColor`, `setDotDiameterPx`, `setDotSpacingPx`, `setPillWidthMultiplier`, and `setCircular`. Add `CarouselAutoPlayController` to advance slides automatically across `CarouselAutoPlayController.LoopMode.WRAP` (default), `PING_PONG`, or `STOP` (`setIntervalMillis`, `setResumeDelayMillis`, `setPaused`, `advanceNow()`). Auto-play automatically pauses when detached, hidden, touched (`setPauseOnTouch`), under system reduced motion (`setPauseOnReducedMotion`), or under TalkBack touch exploration (`setPauseOnTalkBack`), and reports normalized dwell progress (`0f..1f`) via `setOnAutoPlayProgressListener` to drive `SEGMENTED_BAR`.

If the host rejects a scroll, `advanceNow()` returns `false` and keeps the current slide. A rejected automatic advance can retry after one interval. In `STOP` mode, adding another reachable stop after the final dwell allows playback to continue on the next eligible frame. Pause and accessibility settings still apply.

```java
indicator.setStyle(CarouselIndicatorView.Style.SEGMENTED_BAR);
indicator.attachTo(carousel);

final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
autoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.WRAP);
autoPlay.setOnAutoPlayProgressListener(progressBridge);
autoPlay.attach(carousel);
```

Call `autoPlay.close()` when the host leaves the screen permanently. Closing the controller removes queued work, window observers and host listeners. A progress callback can safely close the controller.

**Hardware shader card masking and downsampled blur.** Configure rounded card corners in XML with `parchment_cardCornerRadius` or in Java with `setCardCornerRadius()`. On Android 13 (API 33) and later with hardware acceleration, `MaskedCarouselView` can apply an AGSL `RuntimeShader` analytic rounded-rectangle SDF mask controlled by `setHardwareShaderMaskingEnabled()` and inspectable via `isHardwareShaderMaskingActive()`, falling back cleanly on earlier Android releases and software canvases. The default policy prefers outlines on televisions, low-memory devices and thermally throttled hosts. An explicit setting overrides that preference. For decorative backdrop blur on Android 12 (API 31) and later, Parchment provides the `RenderEffect`-backed `BlurEffects` / `DownsampledBlur` `0.25×` downsampled blur helper (safe no-op on API 21–30).

### Spatial 3D motion and card transforms

Install an opt-in `ItemMotionPolicy` or `SpatialMotionPolicy` on any native collection with `setItemMotionPolicy(policy)` (query via `getItemMotionPolicy()`, re-evaluate on demand with `refreshItemMotion()`). When unset (`null`), the layout and draw paths carry zero overhead; replacing or clearing a policy automatically restores every attached child through `ItemMotionPolicy.reset(view)` (using `ItemMotionPolicy.resetTransformProperties(view)`).

A standard `ItemMotionPolicy` transforms each child from an immutable `ItemMotionPose` supplying adapter position, signed pixel distance from viewport center, normalized progress in `[-1, 1]`, visible fraction, viewport extent, scroll velocity, orientation, and `isReducedMotion()`. For true 3D perspectives, implement `SpatialMotionPolicy.evaluate(ItemMotionPose, MotionTransform3D)` to populate a host-reused `MotionTransform3D` with zero per-frame allocations — controlling 2D translation, scale, X/Y/Z rotation, pivot fractions, opacity, logical `zOrder` (driving automatic back-to-front painting and front-to-back hit-testing), density-squared `cameraDistanceMultiplier`, depth-dimming `dimAlpha`, focal `specularIntensity`, and `visible` back-face culling.

`CardTransformPresets` ships ready-to-use policies covering curved arcs (`arcTable`), legacy 2D cover flow (`coverFlow`) and stacked cards (`stackedCards`), plus seven orientation-aware true 3D `SpatialMotionPolicy` presets:

- `coverFlow3D()`: inward trigonometric foreshortening, overlap pull, Z-ordering, depth dimming, and focal sheen.
- `cylindricalWheel()`: convex circular drum auto-scaled to viewport extent with automatic back-face culling past 90 degrees.
- `cardCube()`: edge-pivoted 90-degree 3D cube transitions with hinge pivots on shared inner edges.
- `bookFlip()`: spine-hinged page flips (RTL- and orientation-aware) with back-face culling past 90 degrees.
- `accordionFold()`: alternating V-fold creases hinged on opposing edges with inward compression.
- `helixDepthWheel()`: sinusoidal cross-axis helical arc with radial tilt and focal magnification.
- `cardDeckStack()`: anchor-collapsed stacked deck with progressive scale, step peeks, fan tilt, and leading-card peel.

```java
gallery.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
```

Every built-in preset cuts cleanly to neutral identity transforms when system reduced motion is enabled and restores all modified properties before recycling or detaching a view. Explore all seven 3D presets live in **Spatial 3D gallery**.

### Interactive card decks

Attach a `CardDeckTouchController` to an `AbstractAdapterView` (such as a `ListView` styled with `CardTransformPresets.cardDeckStack()`) to enable 2D drag-to-peel card gestures with rotational torque, live scaling of the underlying card, critically damped snap-back on cancel, Apple Wallet tap-background-card-to-focus, and an `O(1)` bounded undo stack (`DEFAULT_UNDO_CAPACITY = 64`, or a custom capacity passed to `new CardDeckTouchController(undoCapacity)`).

```java
deckList.setItemMotionPolicy(CardTransformPresets.cardDeckStack());

final CardDeckTouchController deck = new CardDeckTouchController();
deck.setAllowedDirections(true, true, true, false);
deck.setOnCardDismissedListener(dismissListener);
deck.setOnCardUndoListener(undoListener);
deck.attach(deckList);
```

Use `deck.cancelActiveInteraction()` to stop a drag, snap-back or pending dismissal without delivering a dismissal callback. The controller restores the card and releases its transforms. Call `deck.close()` when disposing of the screen.

Tune dismissal feel with `setDismissThresholdFraction` (default `0.38f`), `setMaxTiltDegrees` (default `16f`), `setUnderlyingScaleStep` (default `0.06f`), `setDismissVelocityThresholdPxPerSecond`, `setAllowedDirections(left, right, up, down)`, and `setTapBackgroundToFocusEnabled` (default `true`). Observe live normalized 2D drag progress (`[-1f, 1f]`) with `setOnSwipeProgressListener`, dismissals with `setOnCardDismissedListener`, restores with `setOnCardUndoListener`, and background-card focus changes with `setOnCardFocusListener`. Drive the deck programmatically with `dismiss(SwipeDirection)` (`LEFT`, `RIGHT`, `UP`, `DOWN`), `undoLastDismiss()` (returning a `DismissedCard` record), `bringToFront(position)`, `canUndo()`, `getDismissedCount()`, and `clearUndoHistory()`. The controller exposes directional dismiss and undo accessibility actions (`populateAccessibilityNodeInfo`, `getDismissActionId`, `getUndoActionId`), cuts directly to dismissal under reduced motion, and cleans up all touch and animation state on `detach()`. Try **Spatial 3D gallery** in **Card Deck** mode to swipe, pin, focus background cards, and undo.

### Crop parallax and depth backdrops

`ImageCropParallax` translates an inner image view inside a clipped card frame by `(speed - 1) * centerDistancePx`, clamped strictly to both `maxTravelPx` and the image’s available `overscanPx` margin so blank borders never appear. Inside an `ItemMotionPolicy`, call `applyToImageView(imageView, pose, overscanPx)` on every frame and `ImageCropParallax.resetImageView(imageView)` in `reset(View)`. Under reduced motion, `computeTranslationPx` returns `0f`.

```java
final ImageCropParallax crop = new ImageCropParallax(0.8f, maxTravelPx);
crop.applyToImageView(photoView, pose, overscanPx);
```

For multi-plane scenic backgrounds without allocating extra child views, construct a `DepthBackdropRenderer` (`mobi.parchment.widget.adapterview.backdrop`) from an ordered list of immutable `DepthBackdropLayer(speed, patternSpanPx, primaryColor, accentColor)` specs and call `renderer.draw(canvas, width, height, scrollOffsetPx, vertical, reducedMotion)` from a host or backdrop `Drawable`. Each layer wraps deterministically across 64-bit scroll offsets (`computeLayerPhasePx`), can project scene extents through Parchment’s continuous-strip parallax projection (`computeProjectedOffsetPx`), performs zero per-frame allocations, and freezes cleanly at offset zero under reduced motion. Combine it with `BlurEffects` on Android 12+ for soft depth layering, as demonstrated by the **Depth backdrop & blur** and **Focal crop parallax** toggles in **Tidal atlas**.

### Foldable hinges and multi-pane grids

Describe a foldable display crease in host-view pixel coordinates with an immutable `FoldHingeBounds(hingeRectInHostPx, isVerticalHinge, isSeparating)` (or `FoldHingeBounds.NONE` when flat) and install it with `view.setFoldHingeBounds(bounds)` (`getFoldHingeBounds()`). Because `FoldHingeBounds` uses plain Android `Rect` coordinates, core Parchment stays free of AndroidX WindowManager dependencies while apps map Jetpack `FoldingFeature` bounds into host pixels on layout changes.

```java
final FoldHingeBounds hinge = new FoldHingeBounds(hingeRectInHostPx, true, true);
gridView.setFoldHingeBounds(hinge);
gridView.setSnapAlignment(SnapAlignment.forHinge(hinge, gridView.getWidth(), gridView.getHeight()));
```

On a vertical `GridView` with at least two lanes and a separating vertical hinge, Parchment splits columns proportionally across the left and right panes (`computeLeftLaneCount(hostWidthPx, totalLanes)`) with at least one lane per pane so tiles never straddle the hinge gap. Inspect pane dimensions directly with `leftPaneWidth`, `rightPaneStart`, `rightPaneWidth`, `topPaneHeight`, `bottomPaneStart`, and `bottomPaneHeight`, and use `HingeSpanPolicy` (`SPAN_ACROSS`, `LEFT_PANE_ONLY`, `RIGHT_PANE_ONLY`) to model multi-lane banner alignment policies across panes. `SnapAlignment.forHinge(hinge, hostWidthPx, hostHeightPx)` computes a reading line centered in the upper pane for horizontal tabletop folds or the wider pane (preferring left on equal splits) for vertical book folds, falling back to `SnapAlignment.CENTER` when no hinge is active. Try **Book fold hinge** in **Print selection**.

### Tile visibility and dwell

Use `observeTileExposure(minimumFraction, dwellMillis, listener)` on a native collection. On AndroidX use `RecyclerTileExposure.observe(recyclerView, minimumFraction, dwellMillis, listener)`. Keep the returned `TileExposureSubscription` and close it when the consuming component stops observing.

The main-thread listener receives `onTileEntered(tile)` after a bound item has continuously met its threshold. It receives `onTileExited(tile)` when the visible fraction falls below the threshold. A deadline rechecks geometry even if the viewport is idle. A zero threshold still requires positive area. Separate consumers can register different fractions and dwell times.

`TileExposure` gives the adapter position, nullable stable ID, visible fraction, and a copy of the visible bounds in physical pixels relative to the host. The fraction is the area of the clipped tile divided by the full tile's area. Host padding, parent clipping, carousel crops and a Parchment pinned header affect it. The bounds describe axis-aligned tile geometry. A tile which leaves the viewport reports zero area on exit.

Stable identities follow their tiles across adapter edits. A new adapter starts a new set of visits. Positional adapters start a new visit after a data change. A circular gallery can draw the same identity twice. Its greatest visible fraction counts once. The **Masonry prints** sample shows how many unique coastal prints have remained at least half visible for 600 ms and how many still meet that threshold. Entering and exiting tiles update the current count. The lifetime count survives activity recreation.

### Pinch-to-zoom grid columns

Attach a `GridPinchZoomController` to a `GridView` or `MasonryGridView` with two or more distinct positive column tiers to morph smoothly between column densities with two-finger pinch gestures while keeping the item under the user’s fingers anchored in place.

```java
final GridPinchZoomController pinchZoom =
        GridPinchZoomController.attach(gridView, new int[] {1, 2, 3, 4}, tierListener);
pinchZoom.installAccessibilityActions();
```

Spreading fingers zooms in toward fewer, larger columns; pinching together zooms out toward more, smaller columns. On gesture begin, the controller captures the focal item beneath the pinch focus (resolving it by stable ID when available) and calls `scrollToPositionWithOffset` across each tier transition so the pinched item stays locked at its viewport offset. Control tiers programmatically with `zoomIn()`, `zoomOut()`, and `setColumnCount(columns)`, inspect state with `getCurrentColumnCount()`, `getCurrentTierIndex()`, `getZoomProgress()`, and `isPinching()`, and observe continuous gesture progress with `setOnPinchProgressListener`. Calling `installAccessibilityActions()` exposes **Zoom in** and **Zoom out** actions (`getZoomInActionId()`, `getZoomOutActionId()`) while chaining any existing `AccessibilityDelegate`. Under reduced motion, temporary scale transforms are skipped cleanly. Call `pinchZoom.close()` when the screen is destroyed to restore neutral scale and detach listeners. Try pinching or using **Zoom in** / **Zoom out** in **Print selection**.

### Zero-jump prepend anchoring

Configure `setPrependAnchorPolicy(PrependAnchorPolicy)` on a native collection (read via `getPrependAnchorPolicy()`) to control viewport stability when older messages or newly arrived items are inserted ahead of the visible rows:

- `PrependAnchorPolicy.DEFAULT`: keeps Parchment’s standard data-update anchoring behavior.
- `PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR`: always freezes the anchored visible item’s exact pixel edge in place when items prepend ahead of it, even when the viewport sat at position `0` with zero scroll offset.
- `PrependAnchorPolicy.PIN_TOP_IF_AT_TOP`: stays pinned at index `0` to reveal newly prepended items when the user is already at the very top, while holding the anchored item’s exact pixel edge frozen whenever the user has scrolled down.

```java
feedList.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
feedList.setOnPrependAnchorListener(prependBannerListener);
```

Register `setOnPrependAnchorListener(OnPrependAnchorListener)` to receive `onItemsPrepended(prependedCount, firstNewItemPosition)` whenever prepended rows are anchored above the visible viewport without shifting content — letting you surface a “New items above” pill without interrupting reading. Switch between **Hold anchor on prepend** and **Pin top on prepend** in **Coastal dispatches**.

### Active playback focus

Observe deterministic single-winner autoplay focus on any native collection with `observePlaybackFocus(config, eligibility, listener)` (or the two-argument overload when every row is eligible). Using `TileClipping` viewport geometry with zero per-frame allocations, `ActivePlaybackFocusController` picks at most one eligible visible item closest to `targetFocusFraction`, applies hysteresis to prevent flip-flopping between equidistant items, suppresses decoder churn during fast flings above `maxScrollVelocityPxPerSec`, enforces a `dwellMillis` settle timer before switching winners, and reports the next eligible pre-buffer candidate ahead in the scroll direction.

```java
final PlaybackFocusConfig config =
        new PlaybackFocusConfig.Builder()
                .minVisibleFraction(0.6f)
                .targetFocusFraction(0.5f)
                .maxScrollVelocityPxPerSec(1500f)
                .dwellMillis(150L)
                .hysteresisFraction(0.15f)
                .build();
final ActivePlaybackFocusController playback =
        listView.observePlaybackFocus(config, videoEligibility, playbackListener);
```

`PlaybackFocusConfig.defaults()` uses `minVisibleFraction = 0.6f`, `targetFocusFraction = 0.5f`, `maxScrollVelocityPxPerSec = 1500f`, `dwellMillis = 150L`, and `hysteresisFraction = 0.15f`. Supply a `PlaybackEligibilityPredicate` (`isEligibleForPlayback(position, stableId)`) to filter video rows in mixed photo/video feeds. `OnActivePlaybackItemListener.onActivePlaybackItemChanged(activePosition, activeStableId, nextCandidatePosition, nextCandidateStableId, scrollingTooFast)` fires whenever the winner, lookahead candidate, or fast-scroll suppression changes. Query `getActivePosition()`, `getActiveStableId()`, `getNextCandidatePosition()`, `getNextCandidateStableId()`, and `isScrollingTooFast()` on demand, call `evaluateNow()` after external eligibility changes, and call `playback.close()` on teardown; playback also pauses automatically whenever the host detaches or becomes hidden. Explore this flow in **Shoreline cinema** (`CoastalCinemaActivity`).

### Exploring the sample app

The three illustrated shortcuts open **Tidal atlas**, **Coastal carousel** and **Chapter mosaics**. Use the search button to find an example by name, action or API term. Clear the search to see every entry, grouped by topic.

| Open | Try this |
| --- | --- |
| **Layouts → Configure a grid** | Resize the preview or rotate the device. Turn off adaptive sizing to compare two, three or four lanes. Use **Show all settings** to change the scroll axis. |
| **Layouts → Design a mosaic** | Pick **Pinwheel**. Four prints surround an opening and the last group contains only two prints. |
| **Sections & shelves → Coastal shelves** | Use a D-pad to move across a shelf. Leave the shelf and return to its previous print; each shelf combines `ShelfStateStore`, centered focus alignment, `MagneticSnapPolicy`, `HapticDetentConfig`, `SharedRowPool`, and `AsyncPoolWarmer`. |
| **Sections & shelves → Pinned gallery titles** | With an accessibility service, use the next and previous chapter actions. Activate a title to read its notes. |
| **Sections & shelves → Editorial issue & 1M survey** | Tap chapter headers or **Collapse all** / **Expand all** to fold `SectionAdapter` chapters, watch the `CollapsingChromeTracker` hero and floating **Top** bar respond, scrub with haptic ticks, or switch to **1M survey** and **Jump 750K** (`EditorialIssueActivity`). |
| **Parallax → Shoreline field log** | Open a note from the RecyclerView foreground. The background uses its own print order. |
| **Scrolling & paging → Motion and edges** | Compare the same swipe with **Short flings** on and off. Choose **Handoff**, go to the last print, then swipe up to reveal the outer page. Toggle **Touch prediction (240 Hz)** or **ADPF workload hints (API 36+)** to inspect live drag prediction and burst telemetry. |
| **Scrolling & paging → Spatial 3D gallery** | Switch across all seven 3D `SpatialMotionPolicy` presets (**Cover Flow 3D**, **Cylinder**, **Card Cube**, **Book Flip**, **Accordion**, **Helix**, and **Card Deck**); in **Card Deck**, drag to peel cards, pin plates, tap background cards to focus, and tap **Undo** (`SpatialGalleryActivity`). |
| **Scrolling & paging → Paging** | Use **Go to print**. Compare **Reveal now** with **Go** and watch the current, target and settled positions change. |
| **Touch & focus → Print selection** | Tap one print and hold another to add a range, pinch or choose **Zoom in** / **Zoom out** across 1–4 columns (`GridPinchZoomController`), enable **Drag-select lasso** (`DragRangeSelectController`), or toggle **Book fold hinge** (`FoldHingeBounds`). With a keyboard, try Shift + arrow, Ctrl + Space and Escape. |
| **Touch & focus → Archive prints** | Turn on **Animate edits**. Swipe left to reveal Archive, undo the removal, then hold a grip to reorder. |
| **Data & recycling → Coastal dispatches** | **Receive** follows new reports within 24dp of the end. Scroll back and choose **Older**, then **Receive** again to watch the reading position hold steady; use the overflow menu to switch between **Hold anchor on prepend** and **Pin top on prepend** and watch the prepended-count subtitle. **Latest** returns to the end. |
| **Data & recycling → Row recycling** | Swipe back and forth with caching on and off. Watch the view and bind numbers. Enable prefetch and swipe slowly. **Prepared** counts worker results actually used. Toggle **Fling layer cache (API 29+)** and fling quickly to watch live cached layers drop back to zero on rest or touch while the session peak is retained until toggled off. Toggle **Compiled view factory (XML codegen)** to switch between `LayoutInflater` and the generated `RecyclingCardFactory` with a clean counter reset. **Replace adapter** releases the old views. |
| **Data & recycling → Survey index** | Mark a reading. Jump to 90,001, swap stations and return to the start. Each station has its own 50,000 readings, including independent marks for the same local number. |
| **Data & recycling → Shoreline cinema** | Scroll a mixed reel and photo feed to watch `ActivePlaybackFocusController` pick one active video reel and next pre-buffer candidate, test fast-scroll suppression, viewability impressions, Glide media prefetch, seek coalescing, and simulated error/empty recovery (`CoastalCinemaActivity`). |
| **Code guides** | Find the Compose consumer, Paging bridge test, fragment tab guide, Espresso actions and build instructions. Repository links open only when requested. |

For a Jetpack Compose editorial twin sharing the same Nord Coastal palette, artwork, 3D presets, carousel arrangements, accordions, 1M-row jumps, and simulated fold postures with a live engine switcher, see [Parchment Showcase](../examples/compose/README.md#run-the-showcase).

Each code guide includes offline notes and a selectable repository path. **Read on GitHub** opens the commit or release tag used for the build. Publish that revision to the repository before sharing the APK. When building from a source archive, pass `-PparchmentSourceRevision=<full commit ID or X.Y.Z tag>` to include links. Without a revision the guides stay local. Use `-PparchmentSourceRevision=` for local-only builds from a checkout.

The examples use local data. **Collection load states** simulates retry and refresh. The [Paging bridge test](../recyclerview/README.md#page-remote-data-with-placeholders) exercises AndroidX load and placeholder behavior separately. In the preset player, **View XML** shows the layout to copy. For an Android 12 or newer device with scrolling screenshots, open **Column grid** and try **Capture more** in the system screenshot tool.

**Pattern grid** uses the Mosaic pattern. As you scroll horizontally, four tiles with staggered seams give way to two broad bands and then a portrait beside two details. The nine-print sequence repeats once across the 18-print collection. Choose Mosaic in **Custom setup** to try it on either plane. [Three positions in the pattern](images/pattern-grid.webp)

**Masonry prints** displays the coastal artwork in two columns with its original aspect ratios. Follow the third print into the shorter column. Its top falls alongside the first print.

**Justified prints** groups the same artwork into full-width rows. Resize the gallery to see the prints change rows.

**Coastal carousel** opens a masked strip of coastal photographs paired with `CarouselIndicatorView` and `CarouselAutoPlayController`. Tap the information button in a preview to read that print’s field note, or open the overflow menu to switch among all five presets (**Hero**, **Multi-browse**, **Centered hero**, **Uncontained**, and **Full screen**), toggle **Vertical orientation**, **Circular loop**, **Auto-play slides**, **Tap preview to focus**, and **Mask parallax & focal snap**, and cycle all four **Indicator style** modes (**Worm**, **Expanding pill**, **Scrolling dots**, and **Segmented bar**). Toggle **AGSL SDF mask** to compare the `20dp` rounded card corner radius (`AGSL SDF · 20dp` on API 33+ hardware canvases vs `Outline fallback · 20dp`). **View XML** shows the current preset.

**Spatial 3D gallery** (`SpatialGalleryActivity`) presents twelve coastal folio plates across all seven 3D `SpatialMotionPolicy` presets (**Cover Flow 3D**, **Cylinder**, **Card Cube**, **Book Flip**, **Accordion**, **Helix**, and **Card Deck**) backed by `SharedRowPool`, `AsyncPoolWarmer`, `MagneticSnapPolicy`, and `HapticDetentConfig`. In **Card Deck**, `CardDeckTouchController` lets you peel cards in 2D with live **LIKE** / **NOPE** / **SUPER LIKE** overlays, pin plates, tap background cards to bring them forward, and undo dismissals.

**Editorial issue** (`EditorialIssueActivity`, listed as **Editorial issue & 1M survey**) pairs collapsible `SectionAdapter` chapters (`KEEP_FIRST_ROW_HEADER`), `CollapsingChromeTracker` (collapsing cover banner and hysteretic floating **Top** bar), and a host-paired haptic `SectionScrubber`, and toggles into a 1,000,000-row survey mode with instant **Jump 750K** navigation.

**Coastal cinema** (`CoastalCinemaActivity`, listed as **Shoreline cinema**) exercises `ActivePlaybackFocusController` over a mixed video-reel and still-photo feed alongside `observeTileExposure` impressions, `observeUpcomingMedia` Glide preloads, debounced seek coalescing, and simulated stream error/empty recovery.

**Gallery sections** opens with one full-width print, continues with three photos in a two-column grid and then switches to a mosaic. All three sections scroll together.

**Chapter mosaics** shows Autumn and Winter. Choose **Add Autumn print** to append a fifth print to Autumn. Winter’s opening print, Spruce Reach, moves one adapter position and keeps the featured tile. **Remove Autumn print** restores the original boundary.

**Tidal atlas** opens five illustrated paired layouts. **Choose a walk** changes the example. In Headland passage and Collector’s notes, the print travels three pixels for every four pixels of foreground travel, including when you reverse direction. Headland pairs the centers of unequal-width captions and prints. Collector’s notes pairs the start of each pattern band with its print and aligns the bottoms at the end. Contact sheets cuts between patterned scenes. Tide pool descent pans through one oversized print. Shoreline field log pairs an actionable RecyclerView route with a separately ordered print catalog. Choose **Reduce motion** to hold each print still until the next scene takes over. **Use system motion** returns control to Android. Open the overflow menu to toggle **Hardware background plane** (API 34+ HWC offloading across both `ParallaxView` and `RecyclerParallaxView` walks, showing **Hardware plane · DPU active** vs **Hardware plane · Canvas fallback**), **Depth backdrop & blur** (`DepthBackdropRenderer` + `BlurEffects`), and **Focal crop parallax** (`ImageCropParallax`).

**Custom setup** starts an independent foreground configuration. Choose its layout, axis and scrolling behavior. Grid and pattern controls appear for the layouts that use them. Settings with prerequisites explain when they apply. **Preview collection** opens the player with the chosen rules. **Pair with a background** keeps that foreground and lets you choose a background layout, presentation, and placement policies. The two planes share the foreground’s scroll axis. The five atlas scenes require a fixed number of foreground items per row or column. Turn off adaptive grid sizing before pairing. A background grid can have its own member count, and a patterned background can have its own pattern and aspect ratio. Returning to the setup preserves your choices.

When a finite regular-grid foreground uses **Align both ends**, the sample measures the intervening bands to locate the endpoints. The editor explains the cost and restores your preferred measurement policy when you switch away. The sample contains five scenes. For a much larger adapter, consult the distance and measurement contracts in [Paired parallax](#paired-parallax).

The collection layouts reference theme attributes. `PlaygroundTheme` applies an overlay for each selected option before inflation, so presets and custom collections use the same attribute path.

#### Android TV and Google TV

The [sample](../sample/src/main/java/mobi/parchment) exposes `MenuActivity` in the Leanback launcher. API 21–23 launchers use a density-specific PNG banner. API 24 and later use the vector banner. The app keeps touchscreens and gamepads optional.

On TV, the home screen shows six horizontal lists inside a vertical list. The rails share a row pool and keep their positions in `ShelfStateStore`. Moving focus updates the preview above the rails. The layout reserves 48 dp horizontally and 27 dp vertically for overscan.

- Use **L1** and **R1** or the channel keys to cycle presets. The controller hint bar shows the actions available on each screen.
- In the spatial gallery, use the D-pad to reach the mode selector. The active collection restores its position after recreation. The deck controller owns dismissals and undo history.
- Use the sound control or **M** to toggle TV feedback. An editor with focus keeps ordinary text input. The TV host loads six short sounds through `TvAudioEngine` only when feedback is active and respects the system sound-effects setting.

The [shared activity](../sample/src/main/java/mobi/parchment/host/BaseSampleActivity.java) owns the screen scaffold and cancels pending pool warming under memory pressure. An active screen can warm rows again. Destroying its host closes the warmer.

#### Serving sample artwork over USB

The standard sample loads its six WebPs from the APK. Each visible image shows a lightweight placeholder while Glide fetches and decodes the print for its measured size and crop. Glide can deliver a decoded memory-cache hit immediately. The USB build can also reuse previously fetched image data from disk. Attachment and drawable delivery run on the Android UI thread. [Glide’s caching guide](https://bumptech.github.io/glide/doc/caching.html)

To try HTTP delivery on a USB-connected Android device, start the following server from the repository root and leave it running:

```sh
python3 -m http.server 8734 --bind 127.0.0.1 --directory sample/src/main/res/drawable-nodpi
```

In a second terminal, choose the device serial from `adb devices -l` and run:

```sh
export ANDROID_SERIAL=YOUR_DEVICE_SERIAL
adb reverse tcp:8734 tcp:8734
./gradlew -PparchmentUsbArtwork=true :sample:assembleDebug
adb install -r sample/build/outputs/apk/debug/sample-debug.apk
adb shell am start -n mobi.parchment.sample/mobi.parchment.MenuActivity
```

The USB build requests artwork from `127.0.0.1:8734` on the device. ADB forwards that port to the Mac or PC. Server logs show the first requests, and subsequent visits can use Glide’s cache. If a request fails, the bundled asset supplies the image. Reconnect the forwarding rule after unplugging USB. To return to bundled loading, install a debug build made without the project property. Stop the server with Ctrl-C and remove the mapping with `adb reverse --remove tcp:8734`. Release builds always load the bundled assets.

## Mouse, trackpad and rotary scrolling

Standalone collections accept Android scroll events on their layout axis. A vertical wheel scrolls a vertical collection. A horizontal wheel or Shift + vertical wheel scrolls a horizontal shelf. A shelf leaves an ordinary vertical wheel event available to its parent. On Android 8.0 and later, the focused collection also accepts rotary encoder scroll events.

The scroll distance uses the platform's axis-specific factor, or the theme's preferred list item height on Android 5.0–7.1. Fractional wheel and trackpad deltas accumulate across events from the same device. A collection at its finite edge leaves a further outward event available to its parent.

## Finite edges and fling friction

Native collections use Android’s `EdgeEffect` when a touch drag or fling reaches a finite edge. Use `android:overScrollMode` or `setOverScrollMode` to select `always`, `ifContentScrolls`, or `never`. A circular collection has no boundary. A nested parent receives remaining drag distance before the child shows feedback, and an accepting fling connection can consume the rest of a fling.

Use `setEdgeEffectFactory` to supply an `EdgeEffect` for each requested physical `Gravity` edge, or pass null to restore the platform effect. Android controls the built-in glow or stretch and respects system animation settings. A positive, finite `setFlingFriction(float)` value (clamped to `[ScrollAnimator.MIN_FLING_FRICTION, ScrollAnimator.MAX_FLING_FRICTION]` and readable via `getFlingFriction()`) configures subsequent user flings. Higher friction shortens their travel. The default comes from the platform scroller. Programmatic seeks and release snap timing use their existing curves.

**Platform overscroll and spring physics.** Parchment drives flings, snaps, and seeks with a zero-allocation nanosecond double-precision physics engine (matching AOSP cubic-spline flings and settling reading-line snapped `ListView`/`GridView` flings via velocity-matched C¹ constant deceleration with a built-in critically-damped harmonic spring fallback and zero external dependencies) and delegates finite edge feedback to `android.widget.EdgeEffect` (elastic stretch on Android 12 / API 31 and later; classic glow on API 21–30). Core Parchment intentionally does not bundle AndroidX `SpringForce` / `SpringAnimation` or rubber-band content past finite bounds into empty gutters: doing so would add an external runtime dependency, conflict with Android 12+ stretch conventions, and interfere with nested scrolling and scroll-capture bounds. Applications that want custom edge rendering or spring-driven edge behavior can install their own `EdgeEffect` subclass via `setEdgeEffectFactory(CollectionEdgeEffectFactory)` and tune fling deceleration with `setFlingFriction(float)`.

**Unbuffered high-rate touch and visual drag prediction.** Native collections default to synchronous per-`ACTION_MOVE` drag layout (`isTouchPredictionEnabled() == false`). Call `setTouchPredictionEnabled(true)` to opt into unbuffered high-rate touch ingestion (`requestUnbufferedDispatch`), single-layout-per-VSYNC drag coalescing (flushing pending displacement on pointer lift, cancel, multi-pointer transitions, `requestDisallowInterceptTouchEvent(true)`, or disable so no drag pixels are dropped), and velocity-gated ephemeral canvas drag prediction (inspectable via `getVisualDragPredictionOffsetPx()`). Prediction ramps smoothly between `150 dp/s` and `450 dp/s`, caps its horizon to `min(12 ms, 1.25 × frame interval)`, decays stationary holds within one follow-up VSYNC, brakes decelerating drags (`< 2 dp` snaps cleanly to `0f`), zeroes immediately on direction reversals, clamps strictly to remaining finite content and pager headroom across `ListView`, `GridView`, `GridPatternView`, `MasonryGridView`, and `JustifiedGridView` (including RTL and `reverseLayout`), materializes entering-edge guard cells, section decorations, and continuous pinned sticky-heading offsets without mutating child view translations or skewing visible-position queries (clipping dividers along the scroll-axis padding gutter while preserving breadth overhang, and detaching guard cells cleanly into `BoundViewCache` on release), and delegates stylus strokes on Android 14+ to the platform `MotionPredictor`. Coalescing yields to synchronous layout for `ParallaxView` hosts (keeping foreground and background phase-locked), nested scrolling parents, `requestDisallowInterceptTouchEvent(true)`, and multi-pointer touches; visual drag prediction additionally zeroes on `MaskedCarouselView`, active `EdgeEffect`, severe thermal throttling, adapter updates, visibility changes, `stopScroll()`, and detach.

**ADPF workload hints (API 36+ optional companion).** Core `parchment` and `parchment-recyclerview` contain only Java code. For native hints on Android 16 (API 36) and later, add the matching [`mobi.parchment:parchment-adpf` companion](../adpf/README.md). Attach the sink returned by `AdpfWorkloadHintSink.create()` to an `AbstractAdapterView` with `setWorkloadHintSink(sink)`. The default sink is `null`. When the screen is destroyed, check `getWorkloadHintSink()`, detach your sink with `setWorkloadHintSink(null)` if it is still attached, then call `close()` on it.

By default the host sends CPU-only hints for `TOUCH_DOWN` after at least `100 ms` idle, `FLING_START` at `600 dp/s` or faster, and `PROGRAMMATIC_JUMP`. The collection must be attached, visible, enabled, nonempty and active. A `250 ms` cooldown applies across hints. `ThermalGovernor.Tier.SEVERE` suppresses them.

The published 3.1.0 companion supports CPU hints only. For GPU hints, [build both core and the companion from the 3.2.0 preview](../adpf/README.md#gpu-hints-in-the-320-source-preview). Call `setGpuWorkloadHintsEnabled(true)` to include GPU work in scroll hints. Check `isGpuWorkloadHintsEnabled()` to read the setting, which defaults to `false`. With GPU hints enabled, call `notifyGpuWorkloadIncrease(durationNanos)` before a separate GPU-heavy transition. This sends a GPU-only request to `WorkloadHintSink.notifyGpuWorkloadIncrease(boolean gpu, long durationNanos)` under the same eligibility, cooldown and thermal checks.

The companion’s C11 JNI bridge resolves `APerformanceHint_notifyWorkloadIncrease` dynamically via `dlsym` on API 36+. The [native binaries](../adpf/README.md#behavior-and-packaging) use 16 KB page alignment on 64-bit ABIs and require no `libc++_shared.so`. On earlier Android releases or devices without a usable session, the sink ignores hints (`isActive() == false`).

## Scrolling programmatically

Call `scrollToPosition` on a native collection to reveal an item immediately on
the next layout. It stops an active fling or animated seek and leaves selection
alone, including on a collection configured to select on snap. A fully visible
item stays in place. A partially visible item moves just far enough to fit
between the padded edges. An item larger than the viewport stays in place when
it already covers that space. A completely offscreen item moves to the padded
leading edge, subject to the content bounds. A patterned section with a pinned
heading makes room for the heading when revealing a body tile. A focused row that stays visible
keeps its focused control.

A masked carousel treats a preview as a partially visible card.
`scrollToPosition` opens it at the nearest full-width position. A card
already at full width stays in place. A card outside the strip opens
at the first full slot in reading order, subject to the finite ends.
Use `scrollToPositionWithOffset` to place the exposed edge instead.

```java
listView.scrollToPosition(42);
```

A request can precede the first layout when the adapter already has items.
Finite collections clamp the index and circular collections wrap it. The last
request wins. Pending targets follow granular edits or stable identity on a
refresh. Removing the item or replacing its adapter cancels the request.
Empty collections and passive parallax backgrounds ignore it. In the sample,
open **Go to print** and choose **Reveal now**. A RecyclerView already exposes
its own `scrollToPosition`; the optional pattern layout manager places the
requested tile at the leading edge within the available scroll range.

A data change can arrive while the adapter binds the destination. For
example, a photo can move to a new row while a pattern grid binds the
first tile in its group. The view retries the request once in that layout
and schedules another layout if the data changes again. A new scroll
request takes precedence. Use stable IDs to follow a photo through a full
refresh.

### Completion for an animated request

Pass a `ScrollCompletion` to `view.smoothScrollToPosition(position, completion)` to observe the fate of that request. The method returns `true` for an accepted request, including an item already aligned. An accepted request delivers exactly one callback on the main looper after its outcome is known. A rejected request returns `false` and delivers no callback. Implement `onFinished(ScrollCompletion.Outcome outcome)` in a named listener.

| Outcome | When it is reported |
| --- | --- |
| `COMPLETED` | The seek reached its resting position, including a constrained finite edge. |
| `INTERRUPTED` | Touch, an explicit stop, detachment, adapter replacement or a layout unable to advance interrupted the seek. |
| `REPLACED` | A newer scroll command took ownership. |
| `TARGET_REMOVED` | The adapter removed the target before the request could arrive. |

A callback can also replace an animated scroll before the call returns.
For example, a list accepts a request to scroll to row 35. While it
measures the distance, the adapter calls `scrollToPosition(14)`. The
first request reports `REPLACED` once and the list shows row 14.
A request rejected before acceptance returns `false` and sends no
completion.

A listener may issue a new request from its callback. Granular edits remap a requested position. A full adapter refresh retains its numerical position if that position still exists. Lists, grids and patterned native collections also accept a completion listener on `smoothScrollToItemId(id, alignment, completion)`. The stable-ID overload follows the same item through a full reorder. Its rejected lookup leaves an existing request active. A request belongs to its live host and callback.

The **Go to print** dialog shows the outcome for the most recent animated request. On the optional patterned RecyclerView bridge, call `layout.smoothScrollToPosition(position, completion)`. Its arrival accounts for the final deceleration after AndroidX has found the tile. [Patterned RecyclerView](../recyclerview/README.md)

### Pixel movement and exact offsets

On a native collection, `scrollByPixels(distance)` returns the signed distance consumed immediately. Positive values reveal content farther down or to the right. A finite edge can consume part of the request, or zero. A zero request leaves ongoing motion alone. Call `stopScroll()` to stop a drag, fling, animated seek or pending placement at the current viewport. The next gesture or request can start new motion.

`scrollToPositionWithOffset(position, edge)` places the leading edge of a real item relative to the top or left padding on the next layout. For example, `grid.scrollToPositionWithOffset(42, -12)` places tile 42 twelve pixels before the padded start, subject to finite bounds. The pending item follows the same edits and stable IDs as an immediate reveal. A masked carousel positions the exposed edge within its reachable range.

`getScrollOffsetPixels()` returns a signed `long` in physical scroll-axis pixels. Check for `AbstractAdapterView.UNKNOWN_SCROLL_OFFSET` before displaying it. Center or end alignment can give the first item a negative offset. In a reversed layout, or a masked carousel in RTL, advancing through adapter order decreases the reported offset. An explicit item offset still measures the actual tile from the physical padded top or left. Native patterned, masonry and justified layouts know their scroll coordinates. A finite list can use exact adapter extent metadata. A native layout with no prefix index can report its coordinate while its first cell is drawn. Circular collections, passive backgrounds and a viewport awaiting layout report the sentinel.

The **Pixel controls** sample nudges an actual print, reports how far the viewport moved, and places print 6 at a 24 px reading edge. A patterned RecyclerView supports the same offset query and item placement on its layout manager. Use AndroidX `RecyclerView.scrollBy(dx, dy)` and `stopScroll()` for motion, and read the consumed delta in `OnScrollListener.onScrolled`.


With `parchment_snapToPosition` enabled, `setSelection` jumps to the cell
holding the requested item at the next layout and selects it without
animation. You can install an adapter with rows and call
`setSelection(12)` before the list first draws. If a photo arrives at
the front while the list binds the selected row, stable IDs let the list
follow that row to position 13.

If your adapter calls `setSelection` again while the list looks up
an item ID, the later selection takes priority. This also applies when
an insert triggers the lookup. Use the position in the updated data.

The same ordering applies when a callback runs while the list releases
a prefetched row. If you select row 12 and that callback selects row 27,
the list keeps row 27. If the callback only scrolls to row 27, row 12
stays selected.

When you call `LayoutManager.setSelected` directly on a snapping list,
that selection replaces an earlier request to scroll to a different row.
If the earlier scroll has already placed its row at a custom offset,
the next snap can align the new selection.

If your adapter changes the list’s snap alignment while counting rows,
the list uses the new setting. For example, suppose you request an
offset for row 27 and then select row 12 offscreen. If the callback
enables snapping, the first layout shows row 12. If it turns snapping
off, the first layout keeps the offset for row 27.

A scroll request during the lookup can reveal another row while the
original selection stays in place. On a list with snapping disabled,
asking to select an undrawn row leaves the visible selection alone.
A pending `scrollToPosition` or `scrollToPositionWithOffset` still
takes effect on the next layout. An animated scroll behaves differently.
Calling `setSelection` during an active item seek still ends the seek with
`REPLACED`, even if the requested row is offscreen.

When a refresh and subsequent inserts move a pending selection,
the list resolves its ID before applying the jump. If every lookup
changes the data, the list can report a temporary position in bounds
until a later layout resolves the ID.

If Android saves the list before the row appears, the restored list waits
for data. It uses the row’s stable ID when available and its position
otherwise. A later `setSelection` call on a populated list takes priority.
The restored layout measures the incoming row before aligning it. If you
downgrade the app to an older library, that version may select a different
row when the saved list had no measurements or the row sizes changed. In
Robolectric tests with 2.4.0, a child view sometimes lost focus when data
arrived after an empty layout.

A list with stable IDs restores its visible rows and selection
separately after Android recreates it. If your adapter changes the data
during either lookup, the list checks the result against the new rows.
On a snapping list, a new selection takes priority. Revealing a row with
`scrollToPosition` keeps the restored selection, including a fallback row.

If you load data after an empty layout, the list can still restore a
pending selection. If the saved ID is missing, the list uses the saved
position, clamped to the available rows. Replacing the adapter from
inside `getCount()` while the list is restoring a selection cancels that
restore. A new selection made while a grid checks its item count for a
span lookup also takes priority.

Without stable IDs, an adaptive grid or a grid with a span lookup saves
an item position. If a refresh changes the count while the grid checks
that position, it retries with the updated rows. Restoring a newer
viewport during that check replaces the older one.

Once rows are on screen, an ordinary list without stable IDs saves only
the first cell and its offset. The same applies to a fixed grid without
stable IDs or a span lookup. In those cases, restore the selection
separately if you need it.

With snapping disabled, `setSelection` selects the item if its view is
already drawn. On a finite list the requested position is clamped to the
adapter bounds. Circular scrolling wraps the position in either direction.
A grid or pattern keeps the chosen item when its row or group snaps.
`smoothScrollToPosition` animates there instead, through
the same path a fling takes, so everything that shapes a fling shapes it too:
`android:padding*`, `parchment_scrollWithinContent` (a cell the bound holds
short of its snap point decelerates onto the bound and rests there),
`parchment_isCircularScroll` (the shorter way round, in pixels), and a
`parchment_isViewPager` view, which it crosses page by page rather than being
held to one. It reports `settling` and then `idle` to the scroll listener, and
it selects only under `parchment_selectOnSnap`: the cell at the snap position
when it comes to rest, once; the selection is otherwise `setSelection`'s job.
The position is clamped to the adapter, so anything past the end scrolls to
the last cell and anything negative to the first. It does nothing before the
first layout, on an empty adapter, or when the cell is already at its snap
point; it is ignored while a finger is down, and a touch cancels it the way a
touch cancels a fling. Under `onScreen` it scrolls the minimum that shows the
cell whole.

```java
listView.smoothScrollToPosition(42);
```

The name follows `AbsListView`, which `android.widget.AdapterView` does not
declare, so as with `setOnScrollListener` nothing here overrides or shadows a
platform method.

### Scrub to a named chapter

Place a `mobi.parchment.widget.adapterview.SectionScrubber` beside the collection and give it a view ID and an accessible name such as “Gallery chapter”. Each entry supplies a stable key, a display label and the current first adapter position. Publish a new snapshot after a chapter edit.

```java
final class OpenChapter implements SectionScrubber.OnSectionScrubListener {
    private final GridPatternView<?> gallery;

    OpenChapter(final GridPatternView<?> gallery) {
        this.gallery = gallery;
    }

    @Override
    public void onScrubTo(final SectionScrubber.Section section) {
        gallery.scrollToPositionWithOffset(section.getFirstPosition(), 0);
    }
}

scrubber.setOnSectionScrubListener(new OpenChapter(gallery));
scrubber.setSections(Arrays.asList(
        new SectionScrubber.Section(9, "Autumn", 0),
        new SectionScrubber.Section(12, "Winter", firstWinterPrint)));
```

For AndroidX, call the pattern manager’s `scrollToPositionWithOffset` in the listener. Register an independent listener with `addOnViewportChangedListener` and pass `state.getFirstVisiblePosition()` to `scrubber.showPosition` to keep the thumb in sync with the committed layout. This updates the indicator without requesting movement or selection. `scrubToKey(key)` requests the current opening of an available chapter and reports whether it dispatched a jump. The host’s finite bounds still constrain the final offset.

Keys must be unique across all entries. List populated chapters in increasing order of first position. A first position of `-1` marks an empty chapter. During a drag the thumb keeps the chapter order under the finger and resolves each stable key against the latest snapshot. If the active opening moves, the listener receives its new position. A removed or empty chapter receives no further requests. An empty snapshot disables the control when the active gesture ends. Disabling or detaching the scrubber cancels the drag immediately.

Snapshot storage scales with chapter count. A first-visible update uses a binary search and key lookup uses a hash map.

To emit tactile `SCRUB_TICK` detents when scrubbing crosses chapter boundaries, install a scrubber-local configuration with `scrubber.setHapticDetentConfig(HapticDetentConfig)` (read via `getHapticDetentConfig()`) or pair the scrubber with the collection via `scrubber.setHapticHost(gallery)` so it inherits the collection’s configured [haptic detents](#haptic-detents) automatically.

Directional keys and accessibility forward/back actions advance one chapter at a time. Accessibility services can read the active label and use Android’s range action to reach either endpoint. Android restores the active key when the view ID and the updated chapter snapshot are available. In the sample’s **Chapter mosaics** gallery, scrub between Autumn and Winter, add an Autumn print and revisit Winter.

### Seeking an item by ID

A native `ListView`, `GridView` or `GridPatternView` with a stable-ID adapter
can animate to an item using a reading line for this request. The following call
places the leading edge of its cell one quarter of the way through the padded
viewport. A grid aligns the row or column and a pattern aligns the whole group.

```java
boolean accepted = gallery.smoothScrollToItemId(savedPrintId, new SnapAlignment(.25, 0, 0));
```

Passing `null` uses the collection's current snap rule. A subsequent drag or
position seek uses the collection's configured reading line. The seek respects
finite bounds and the circular seam, follows the ID across notified edits and
stops if the item disappears or the adapter is replaced. A touch or another
accepted request can take over. The method returns `false` when the collection
has no laid-out items, its adapter has no stable IDs, the ID is unknown or the
user is dragging. An unknown ID leaves an accepted seek running. The host
keeps its keyboard focus rules. A collection configured to select on snap
selects the requested item when it lands.

Adapters can implement `StableIdLookup` to resolve an ID in their own index.
The host validates the indexed row and rechecks the target when the binding
generation changes. Without an index it searches adapter order and uses the
first match. Stable item IDs should identify distinct rows. In the sample’s
**Chapter mosaics**, add an Autumn print and choose **Return to Winter’s
opening print** to find the same Winter print at its new position.

On RecyclerView, resolve the stable ID using the adapter’s current ID index,
set the resulting target position on an AndroidX `LinearSmoothScroller`, and
start it through the layout manager. Its `calculateDtToFit` hook can align the
cell to a padded reading line. Re-resolve the ID after adapter mutations if
the request should follow the same item.

## Upcoming media

Register `observeUpcomingMedia(listener)` on a native collection, or `RecyclerUpcomingMedia.observe(recyclerView, listener)` on a patterned AndroidX collection. The listener receives `onMediaRequested(MediaTarget)` for up to two upcoming stable items selected from the adjacent layout area. Each target has its signed item ID, global adapter position and target width and height in physical pixels. The collection reads adapter metadata without binding future views. Image loading stays in the application.

The forecast begins in the layout’s forward direction. Physical scrolling selects the next area in the direction of movement. A reversal, a geometry change, a new adapter, or an item entering the viewport can retire a request. `onMediaCancelled(target)` receives the same target instance. Close the `MediaForecastSubscription` to clear all remaining work. Callbacks run on the main thread and can close the subscription.

Patterned and spatial hosts report tile slot dimensions. On AndroidX the slot includes any item margins or decorations. A masked carousel requests the full artwork width behind its preview. Intrinsic dimensions are `MediaTarget.UNKNOWN_SIZE` until the layout can predict them. A regular grid can predict its cross-axis lane size. A native list with an `ItemExtentProvider` or `FixedItemExtentProvider` can report its known scrolling-axis extent. A positional adapter without stable IDs yields an empty forecast.

The **Justified prints** catalog displays the next print and its target size. Its Glide preloads share the visible artwork’s downsampling, crop framing and resource model. When the forecast cancels a target, the sample clears its speculative Glide request.

## Independent viewport observers

Register each component with `addOnViewportChangedListener(listener)` on a native collection or a patterned RecyclerView layout manager. Remove that instance with `removeOnViewportChangedListener(listener)` when the component stops observing. Registrations use object identity. Registering the same listener twice delivers one callback.

In Kotlin, passing `::showRange` separately to the add and remove methods can create two different listener objects. The original listener can still receive updates. If your screen has a `showRange(host: View, state: ViewportState)` method, store its listener in a property and reuse it when the screen stops observing.

```kotlin
private val rangeListener = OnViewportChangedListener(::showRange)

fun startObserving() = gallery.addOnViewportChangedListener(rangeListener)

fun stopObserving() = gallery.removeOnViewportChangedListener(rangeListener)
```

In Java, a component that implements `OnViewportChangedListener` can register and remove itself.

```java
public void startObserving() {
    mGallery.addOnViewportChangedListener(this);
}

public void stopObserving() {
    mGallery.removeOnViewportChangedListener(this);
}
```

Each listener receives the current `ViewportState` on the main looper, then receives distinct snapshots after layout or motion. Changes within one looper turn can coalesce. The callback runs outside layout and may change its own registration or issue a scroll request. Read `getViewportState()` (`gallery.viewportState` in Kotlin) for the same immutable value on demand.

- `getWidthPixels()` and `getHeightPixels()` measure the space inside the host padding. A size change can produce a callback while the gallery is at rest.
- `getFirstVisiblePosition()` and `getLastVisiblePosition()` give layout endpoints. A circular list can wrap from the final position to zero. A patterned group can span several positions, including tiles outside the clipped area.
- `getFirstVisibleEdgePixels()` gives the first item's physical top or left edge measured from the start padding. A partly clipped item can have a negative edge.
- `getItemCount()`, `isVertical()`, `getScrollState()` and `getScrollOffsetPixels()` report the collection size, axis, motion and signed offset. The exact offset uses `AbstractAdapterView.UNKNOWN_SCROLL_OFFSET` when the layout cannot determine its pixel origin.
- An unavailable layout yields `ViewportState.EMPTY`. A laid-out empty collection retains its viewport dimensions and has endpoint positions of −1.

Native views also support independent synchronous displacement and motion events. Use `addOnScrollListener(listener)` and `removeOnScrollListener(listener)`. The existing `setOnScrollListener(listener)` still replaces the primary listener. A listener registered both ways receives one event until both registrations end. On AndroidX use RecyclerView’s existing additive scroll listeners. The **Scroll listener** catalog example lets you pause the visible range while its displacement readout continues updating.

## Scroll listener

`setOnScrollListener` reports scrolling on every native collection view. It takes the shape
of `RecyclerView.OnScrollListener` rather than `AbsListView.OnScrollListener`: a
state change and this frame's movement, not visible item positions.
`android.widget.AdapterView` declares no `setOnScrollListener`, so nothing here
overrides or shadows a platform method.

```java
public static final class ParallaxHeader implements OnScrollListener {
    private final View mHeader;

    public ParallaxHeader(final View header) {
        mHeader = header;
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        final float shift = displacement / 2f;
        final float translation = mHeader.getTranslationX() + shift;
        mHeader.setTranslationX(translation);
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        mHeader.setSelected(scrollState == ScrollState.idle);
    }
}

listView.setOnScrollListener(new ParallaxHeader(header));
```

`onScrolled` fires after each layout step that moves content and carries the
signed distance along the scroll axis. During a touch drag, each accepted
`ACTION_MOVE` lays out its displacement before returning. Several moves may
arrive before the display draws. Flings and snaps advance on animation frames. Parchment scrolls one axis at a
time, so that is one value rather than a `(dx, dy)` pair with one half always
zero. The sign is Parchment's own, not RecyclerView's: it is the displacement
applied to the content, so positive moves cells toward larger coordinates (right,
or down when `parchment_orientation` is `vertical`) and negative moves them
toward the start. RecyclerView's `dx`/`dy` measure the viewport instead and so
carry the opposite sign; the parameter is called `displacement` rather than `dx`
to keep that difference visible at the call site.

The distance reported is what the cells actually moved, not what was asked for: a
fling that runs into the first or last cell reports only the part that landed,
and a frame that moves nothing reports nothing at all. A jump is not a scroll, so
`setSelection` and a data set change report no displacement.

`onScrollStateChanged` fires only when the state changes, so it never reports the
same state twice in a row:

| `ScrollState` | When |
|---|---|
| `dragging` | a finger is moving the content, past the touch slop |
| `settling` | the content is moving on its own: a fling, a snap, a tap-to-snap, a programmatic move, or `smoothScrollToPosition` |
| `idle` | nothing is moving |

A gesture that never passes the touch slop reports nothing at all. Both callbacks
run after the frame's layout, so a listener that reads the view sees the cells
where they landed rather than half-updated; within a frame `onScrolled` comes
first, so `idle` always means every movement has already been reported. An
animation that starts and comes to rest within a single frame, as a short snap
or a smooth scroll on a stalled main thread can, still reports `settling` and
then `idle`, after that frame's `onScrolled`.

What is reported is a change, not a snapshot: a listener set while the content is
already moving is told the current state on the next frame if it differs from the
last state reported on this view, and told nothing if it does not — so setting the
same listener twice mid-gesture does not repeat `dragging`. Setting a listener
costs no extra animation frames.

### Current, target and settled items

Use `view.getScrollItemState()` for a page indicator or an action that waits for motion to finish. The immutable `ScrollItemState` reports adapter positions independently of selection and keyboard focus.

- `getCurrentPosition()` follows the cell nearest the configured snap alignment. A grid or mosaic reports the representative item in that cell. During free scrolling it follows the first visible body item.
- `getTargetPosition()` follows an accepted smooth scroll, pager fling or snap. During a drag on a snapping list it reports where releasing at the current position would land. A free fling or a nested fling shared with a parent may have no known target and returns `AdapterView.INVALID_POSITION`. A replacement request changes the target immediately.
- `getSettledPosition()` retains the last committed idle item throughout a gesture or animation. Once idle, all three positions describe the actual viewport. At a finite edge, the closest reachable alignment can belong to a different item than the requested target.

`getScrollState()` identifies the motion phase. An empty viewport, a pending replacement adapter or a passive parallax background yields `ScrollItemState.EMPTY`. Implement the default `OnScrollListener.onScrollItemsChanged(view, state)` method to receive distinct snapshots after layout or an accepted smooth scroll. The **Paging** sample displays all three positions. On the patterned RecyclerView bridge, query the attached `PatternSnapHelper` from a normal RecyclerView scroll or layout callback.

## The inherited `AdapterView` surface

All six native collection views extend `android.widget.AdapterView`, so they
inherit its whole public API. On `ListView`, `GridView`, `GridPatternView`,
`MasonryGridView`, `JustifiedGridView` and `MaskedCarouselView`, these members
answer from the layout engine's own cells and its viewport position index rather
than from state Parchment never maintained:

| Member | What Parchment reports |
|---|---|
| `getCount()` | `getAdapter().getCount()`, or 0 with no adapter |
| `getFirstVisiblePosition()` | the first adapter position with a cell on screen; 0 when nothing is on screen |
| `getLastVisiblePosition()` | the last adapter position with a cell on screen; `INVALID_POSITION` when nothing is |
| `canAnimate()` | true when an `android:layoutAnimation` is set and the adapter has items, so the animation runs |
| `setEmptyView(View)`, `getEmptyView()` | the empty view is shown and the adapter view hidden whenever the adapter is null or empty, re-checked on every adapter change |
| `getPositionForView(View)` | the adapter position of a child, or `INVALID_POSITION` |
| `getItemAtPosition(int)`, `getItemIdAtPosition(int)` | read straight from the adapter, as on the platform widget |
| `getSelectedItemPosition()`, `getSelectedItem()`, `getSelectedItemId()`, `getSelectedView()`, `setSelection(int)` | Parchment's own selection |
| `setOnItemClickListener`, `performItemClick` and the three listener getters | unchanged framework behaviour |
| `setOnItemLongClickListener`, `setOnItemSelectedListener` | the framework's, plus Parchment's own bookkeeping |

**What "visible" means.** A cell counts as visible when it has at least one
pixel inside the viewport measured inside `android:padding*`: its end is past
the start edge and its start is before the end edge. Parchment attaches cells
slightly outside that box — one starting exactly at the end edge, and one
scrolled off the start whose `parchment_cellSpacing` gap still shows its
divider — and those are not reported as visible, so the numbers describe what
is on screen rather than what is attached.

That rule is the platform `ListView`'s everywhere except one offset. A platform
`ListView` keeps a row whose end is flush with the start edge, with none of it
on screen, and counts it; but it only ever *adds* such a row when scrolling
forward, so the same content scrolled to from the other direction reports a
different first visible position. Parchment reports the same pair whichever way
the content arrived, and therefore reports 1 where a platform `ListView`
scrolled forward by exactly one row reports 0 — and the same one row out at
that offset with padding, which is not separately tested. Everywhere else the
two agree, pinned side by side on the first layout, on an empty adapter, with
padding, with a viewport smaller than its padding, and one pixel past the start
edge (`aCellOnePixelPastTheStartEdge_matchesThePlatformListView`,
`withPadding_aCellEndingInsideTheStartPadding_isNotVisible`,
`aCellWithItsEndOnTheStartEdge_isWhereParchmentAndThePlatformListViewDisagree`).

**Positions, not cells.** A `GridView` cell holds
`parchment_numberOfViewsPerCell` adapter positions and a `GridPatternView` cell
holds one repeat of the pattern, so the first visible position is the first
position inside the first visible cell and the last is the last position inside
the last visible cell. A partly filled last cell reports only the positions the
adapter really has. A `GridPatternView` group's items do not all span the
group, so a group counted as visible can hold an item that is itself off
screen; the pair always covers every item on screen.

**Circular scrolling.** With `parchment_isCircularScroll` the reported
positions are always real adapter positions, never the wrapped ones the engine
uses internally. Across the wrap point the first visible position is greater
than the last, so read them as two independent positions rather than as a range
to iterate.

**Changing the adapter.** `setAdapter` removes the previous adapter's cells
and observers. The next layout binds children from the new adapter at the
current scroll position, bounded to its item count. Passing `null` clears the
children and selection immediately. An in-flight smooth scroll can continue
toward a target the replacement adapter holds.

**The empty view.** `setEmptyView(View)` works past the moment it is called.
The view re-checks which of the two to show when an adapter is set, when the
data set changes or is invalidated, and when it is attached after a change it
missed while detached. Through `setAdapter` and data set changes it matches
`android.widget.ListView` step for step; on the re-attach it does more, because
a platform `ListView` unregisters its observer while detached and never
re-evaluates on attach, so it comes back showing the wrong one of the two
(`aDataSetChangeWhileDetached_isPickedUpWhereAPlatformListViewMissesIt`). With
no empty view set nothing touches the view's visibility, which is the
framework's own guard.

### Loading, an empty result, and retry

Give the collection a sibling view for its empty state with `list.setEmptyView(message)`. Parchment switches their visibility as the adapter gains or loses items. The screen owns the request and its outcome. In the sample catalog, **Collection load states** lets you select a simulated response, load it and retry a failure. [Sample screen](../sample/src/main/java/mobi/parchment/CollectionLoadStatesActivity.java) · [Android empty-view contract](https://developer.android.com/reference/android/widget/AdapterView#setEmptyView(android.view.View))

| Request | No loaded rows | Previously loaded rows |
| --- | --- | --- |
| In progress | Show loading text and a progress indicator. | Keep the adapter and its scroll position. Show a refresh indicator. |
| Successful | Publish the result. An empty result shows the empty message. | Replace the rows with the successful result, including an empty result. |
| Failed | Explain the failure and show a Retry button. | Keep the rows visible and show the failure and Retry beside them. |

Keep the failed request’s parameters so Retry repeats that operation, even if the user has since changed controls for the next request. Disable duplicate submissions while a request is running. In a screen with an asynchronous data source, observe the latest request from a lifecycle-aware owner and display its current state after recreation. The sample saves the simulated response and attempt, cancels the departing screen’s timer, and resumes a pending attempt on the new screen. Its status text uses a polite accessibility live region, and Retry is a standard Android button.

**Row gestures.** Call `setOnItemGestureListener(listener)` to enable drag
and swipe for eligible rows. A long press picks up a row when
`canDrag(position)` returns true. Drop it over another row to receive
`onMove(from, to)`. Holding it at either viewport edge scrolls to further
items. A perpendicular swipe of at least half the row's breadth calls
`onSwipe(position, direction)` when `canSwipe(position, direction)` allows
it. Directions are `View.FOCUS_LEFT` and `View.FOCUS_RIGHT` for a vertical
list, or `View.FOCUS_UP` and `View.FOCUS_DOWN` for a horizontal list.

The callback owns the data. For a reorder, move the item to its destination
in the model, call `notifyItemRangeMoved(from, to, 1)`, and return true. A
swipe can remove the item, archive it or perform another app action. Return
true when the action succeeds. Eligible rows also expose accessibility
actions for moving one position earlier or later and swiping in each
permitted direction. Pass null to remove the listener and cancel a gesture.

To limit touch pickup to a grip, override `getDragHandle(row, position)`.
Return a visible, enabled descendant that leaves long presses to the row.
Returning the row keeps whole-row pickup. Returning null disables touch
pickup for that row. A press outside the grip can still invoke the row's
long-click listener. Swipes and accessibility moves remain available under
their existing eligibility rules.

Use `onDrawDropTarget` for insertion feedback. The canvas uses the target
view's local coordinates and clips drawing to its bounds. For example, a
vertical list in increasing order can paint the insertion edge with a
reusable paint and a thickness in pixels.

```java
@Override
public View getDragHandle(final View row, final int position) {
    return row.findViewById(R.id.grip);
}

@Override
public void onDrawDropTarget(
        final Canvas canvas, final View target, final int from, final int to) {
    final int top = to < from ? 0 : target.getHeight() - mThickness;
    canvas.drawRect(0, top, target.getWidth(), top + mThickness, mMarker);
}
```

The picked row is lifted above its neighbors and regains its original elevation and translation on release or recycling. Use an opaque row background to keep its label legible. The target follows the pointer as the list scrolls. The drawing callback
can run on every frame. Keep data changes in `onMove`. The marker disappears
when the pointer leaves a valid destination, the drag ends or it is cancelled.

The **Archive prints** catalog example reveals an Archive button when the user swipes a print or activates its Actions button. Hold the dotted grip on a closed row and drag it to another print. A line shows the insertion edge. The grip gives way to the action buttons while a row is open. Only one stable print ID owns the open controls. Reordering keeps those controls on the same print. Archiving removes the model by ID. Undo inserts it before its saved successor, or appends it when the print came from the end. The activity saves the order and pending undo across recreation.

Implement `OnItemGestureListener.getSwipeActionLabel(position, direction)` to give a permitted swipe its localized outcome, such as “Show actions for Lantern glass”. A null or empty label uses the directional default. Accessibility and touch deliver the same `onSwipe` callback. A real, focusable button gives keyboard users a way to perform the action.

**Item animations.** Call `setItemAnimationsEnabled(true)` to animate granular
adapter updates. Visible survivors move from their former coordinates, new
rows fade in, changed rows brighten back to their bound alpha, and removed
rows fade out in the collection overlay. Consecutive updates before a layout
compose their old-to-new positions. Turning animations off, replacing the
adapter or detaching the collection releases outgoing rows and restores
adapter-supplied alpha and translation.

**Keyboard and D-pad.** Native collection views default to `ViewGroup.FOCUS_AFTER_DESCENDANTS` when `android:descendantFocusability` is not declared in XML, so D-pad entry lands directly on focusable row controls while falling back to the host when rows contain no focusable descendants. Arrow keys move to the next enabled adapter item in the chosen direction and bring it into view incrementally without teleporting, throttling held repeats (`90 ms`) while preserving prefetch and ARR/ADPF continuity. Grids preserve the current lane when possible, patterned grids use item rectangles across spans and groups, and single oversized items (`count == 1`) scroll in smooth viewport steps. In circular mode, arrows along the scroll axis wrap across the seam. An arrow at a finite edge stays available for the containing screen to move focus. Focusable controls inside a row receive keys first; unhandled `KEYCODE_DPAD_CENTER`, `KEYCODE_ENTER`, `KEYCODE_NUMPAD_ENTER`, and `KEYCODE_BUTTON_A` dispatch visual press state, long-press (`onLongClick` with `HapticFeedbackConstants.LONG_PRESS`), and click (`onClick` with `SoundEffectConstants.CLICK`). `PAGE_UP`, `PAGE_DOWN`, `MOVE_HOME`, `MOVE_END`, `BUTTON_L1`, `BUTTON_R1`, `CHANNEL_UP`, and `CHANNEL_DOWN` jump by page or boundary, `KEYCODE_BUTTON_B` cancels active multi-select without swallowing back navigation when inactive, and `SOURCE_JOYSTICK`/`SOURCE_GAMEPAD` streams drive navigation via `AXIS_HAT_X`/`AXIS_HAT_Y`, left-stick `AXIS_X`/`AXIS_Y` deadzone hysteresis and repeat cadence, and trigger paging. Directional moves automatically emit `SoundEffectConstants` (silent at boundary no-ops). See [Android TV, Google TV and 10-foot UI](#android-tv-google-tv-and-10-foot-ui) for full living-room setup.

An empty adapter releases keyboard and touch-mode focus. When rows arrive,
the collection reapplies the requested focus settings. The focus-state
comparison with platform `ListView` runs on APIs 24, 25 and 36.

**Accessibility.** The collection node reports row and column counts. Each
attached item reports its current row, column, spans and selected state.
Pattern groups occupy consecutive rows in a vertical collection and
consecutive columns in a horizontal collection. Their definitions determine
the space each group occupies. Scroll-forward and scroll-backward actions
move by the viewport inside the padding. From API 23, the corresponding
directional actions are also available. A finite edge exposes only the
actions that can still move the view. Scroll events carry the adapter count
and visible positions.

**Touch slop.** A standalone drag starts when the finger travels beyond the
device’s touch slop along the scroll axis. Its first movement applies the
distance beyond that threshold. Later moves and reversals apply their full
deltas. An accepting nested parent receives the full first distance so it can
account for the pixels consumed by the parent and child.

**Nested scrolling.** All six native collection views act as platform nested-scrolling
children on API 21 and later. A cooperating parent can consume drag distance
before Parchment moves, then consume the remaining distance at an edge. The
parent can also take a fling before Parchment starts one. Set
`android:nestedScrollingEnabled="false"` or call
`setNestedScrollingEnabled(false)` to opt out.

**Not supported.** Three inherited getters — `getOnItemClickListener()`,
`getOnItemLongClickListener()` and `getOnItemSelectedListener()` — are `final`
in the SDK stubs and cannot be overridden; they answer from `AdapterView`'s own
fields, which is correct here because Parchment sets those listeners through
`super`.

A detached view reports nothing visible, because the engine drops its cells on
detach; a platform `ListView` keeps its children and keeps reporting them
(`aDetachedView_reportsNothingVisible_whereAPlatformListViewKeepsItsChildren`).

## XML attributes

The following attributes apply to `ListView`, `GridView` and `GridPatternView`.
For `MasonryGridView`, use `parchment_numberOfViewsPerCell` for the fixed column
count and `parchment_cellSpacing` for the gaps. [Masonry photo grids](#masonry-photo-grids)
For `JustifiedGridView`, `parchment_targetRowHeight` sets the preferred height and `parchment_cellSpacing` sets the horizontal and vertical gaps. [Justified photo rows](#justified-photo-rows)
For `MaskedCarouselView`, `parchment_carouselPreset` selects `hero`, `multiBrowse`, `centeredHero`, `uncontained`, or `fullScreen`, `parchment_preferredCardWidth` sizes the multi-browse and uncontained arrangements, `parchment_cardCornerRadius` sets the card corner radius and `parchment_cellSpacing` sets the resting gap. [Masked photo carousels](#masked-photo-carousels)

| Attribute | Type | Description |
|-----------|------|-------------|
| `parchment_orientation` | `horizontal` or `vertical` | Scroll direction |
| `parchment_useLogicalDirection` | boolean | Follow the horizontal host’s resolved Android layout direction |
| `parchment_reverseLayout` | boolean | Place increasing adapter positions toward the top or left |
| `parchment_stackFromEnd` | boolean | Open at the last band and align short content at the end of the layout |
| `parchment_cellSpacing` | dimension | Space between cells; outer padding comes from `android:padding*` |
| `parchment_isCircularScroll` | boolean | Wrap from the last item back to the first |
| `parchment_alignCircularItems` | boolean | Use the configured snap position or a custom reading line in a circular collection. Defaults to false. |
| `parchment_snapToPosition` | boolean | Settle on a cell after a scroll or fling |
| `parchment_snapPosition` | `center`, `start`, `end`, `onScreen` | Where a cell settles |
| `parchment_selectOnSnap` | boolean | Fire `OnItemSelectedListener` when a snap completes |
| `parchment_selectWhileScrolling` | boolean | Follow the nearest item while moving under start, center, or end snap. Default circular scrolling uses onScreen and keeps the explicit selection. |
| `parchment_scrollWithinContent` | boolean | Keep the content inside the view: the first cell stops at the start edge and the last at the end edge; see Snapping |
| `parchment_isViewPager` | boolean | One page per gesture, ViewPager style |
| `parchment_viewPagerInterval` | integer, or `viewport` | How far one ViewPager gesture pages. `viewport` (or `0`, or unset, the default) advances every cell that fits the viewport whole; `N` advances exactly N cells. Values below zero are read as `viewport` |
| `parchment_divider` | drawable or colour | Drawn on every edge internal to the content and on none at its outer boundary: between adjacent cells and between the items stacked inside one |
| `parchment_dividerSize` | dimension | Divider thickness along the scroll axis; without it the drawable's intrinsic size along that axis is used, and a colour has none, so a colour divider with no size paints nothing |

**GridView rows and columns.** A vertical grid with
`parchment_numberOfViewsPerCell="4"` has four columns. By default each item
uses one column, so eight items fill two rows. In a horizontal grid the same
attribute sets the number of rows. Use per-item spans for a heading or wider
card anywhere in the adapter. Choose `GridPatternView` for repeating layouts
whose tiles have explicit positions and can span both axes.

| Attribute | Type | Description |
|-----------|------|-------------|
| `parchment_numberOfViewsPerCell` | integer | Available columns (vertical) or rows (horizontal) |
| `parchment_minLaneSize` | dimension | Choose the lane count from the available width (vertical) or height (horizontal). Takes precedence over the fixed count. |
| `parchment_gravity` | `left`, `right`, `top`, `bottom` flags | Where shorter views sit inside a wrapping cell |

**Adaptive grids.** Give a regular grid a minimum lane size to fit more columns or rows as its own window or pane grows.

```xml
<mobi.parchment.widget.adapterview.gridview.GridView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:parchment="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:padding="16dp"
    parchment:parchment_orientation="vertical"
    parchment:parchment_cellSpacing="12dp"
    parchment:parchment_minLaneSize="120dp" />
```

At mdpi, this grid fits two columns at 415 dp wide. At 416 dp it fits exactly three 120 dp lanes, two 12 dp gaps and 32 dp of padding. A horizontal grid applies the same calculation to its height. The minimum controls the number of lanes. Each child still uses its own layout parameters and the grid's gravity, so a card with a fixed width can be narrower than its lane. A short final band uses the same lane capacity as a full band.

The grid uses the cross-axis space offered during measurement, including an `AT_MOST` cap for `wrap_content`. With an unbounded cross axis, or less room than one lane, it uses one lane. Adaptive mode requires a positive minimum and nonnegative cell spacing. To switch policies in code, call `grid.setMinLaneSize(minimumPixels)` or `grid.setFixedLaneCount(count)`. Read `grid.getResolvedLaneCount()` after measurement to get the effective count. If the app chooses its sizing policy at runtime, reapply that choice when recreating the view.

When resizing changes the count, Parchment keeps a visible focused item or the leading visible item anchored within the new grouping, subject to the content bounds and the configured snap. A parallax grid still treats each band as one scene. Resizing can change the first item in a band and therefore its scene key. [Paired layouts](#paired-parallax)

Open **Adaptive grid** in the sample app and resize or rotate it to see the same prints reflow.

**Per-item spans.** Call `grid.setSpanSizeLookup(new GallerySpans())` on a regular `GridView` to reserve a different number of lanes for each adapter item. Import `GridSpanSizeLookup` from `mobi.parchment.widget.adapterview.gridview`. The lookup receives the adapter position and current lane count. This example works with either a fixed or an adaptive grid.

```java
private static final class GallerySpans implements GridSpanSizeLookup {
    @Override
    public int getSpanSize(final int position, final int laneCount) {
        if (position == 0) return laneCount;
        if (position == 1) return Math.min(2, laneCount);
        return 1;
    }
}
```

In three columns the heading fills the first row. The featured print and one ordinary print share the second row. In two columns the featured print occupies its own row. The same rules apply to rows in a horizontally scrolling grid. Items stay in adapter order. If the next item needs more lanes than remain in a band, it starts a new band and leaves the unused lanes empty. A fill-sized child occupies its reserved lanes and their interior gaps. A narrower child uses the grid's cross-axis gravity within that space.

Return a value between one and `laneCount`, inclusive. An out-of-range result throws `IllegalArgumentException` when the grid queries that position. Look up spans from your data without binding a view. Notify the adapter when the data that determines a span changes. Call `setSpanSizeLookup(null)` to return to ordinary one-slot placement. Reinstall the lookup when recreating the view. The **Featured prints** sample demonstrates the full-width heading and two-lane print. [Adapter update notifications](ADAPTER_UPDATES.md)

The grid caches placements as it reads them. A first jump to a distant position reads the preceding span values. A request for the exact total band count, such as an accessibility query, can read the whole adapter. Subsequent visits reuse the cached prefix. Keep the lookup inexpensive and send range notifications for local edits so the grid can keep the entries before the change.

GridPatternView:

| Attribute | Type | Description |
|-----------|------|-------------|
| `parchment_ratio` | float | Aspect ratio of one grid cell |

**`MasonryGridView` attributes.** All six native collection views also inherit
`android:focusable` and `android:nestedScrollingEnabled` from
`AbstractAdapterView`; `MasonryGridView`, `JustifiedGridView`, and
`MaskedCarouselView` ignore `parchment_useLogicalDirection`,
`parchment_reverseLayout`, `parchment_stackFromEnd`, and
`parchment_alignCircularItems`. [Masonry photo grids](#masonry-photo-grids)

| Attribute | Type | Default | Description |
|-----------|------|---------|-------------|
| `parchment_numberOfViewsPerCell` | integer | `2` | Fixed number of masonry columns (configurable at runtime via `setFixedLaneCount(int)`) |
| `parchment_cellSpacing` | dimension | `0dp` | Gap between columns and between consecutive items in the same column |

**`JustifiedGridView` attributes.** [Justified photo rows](#justified-photo-rows)

| Attribute | Type | Default | Description |
|-----------|------|---------|-------------|
| `parchment_targetRowHeight` | dimension | `120dp` | Preferred row height used by Knuth-Plass row breaking (configurable at runtime via `setTargetRowHeight(int)`) |
| `parchment_cellSpacing` | dimension | `0dp` | Horizontal and vertical gap between photos and rows |

**`MaskedCarouselView` attributes.** [Masked photo carousels](#masked-photo-carousels)

| Attribute | Type | Default | Description |
|-----------|------|---------|-------------|
| `parchment_carouselPreset` | `hero`, `multiBrowse`, `centeredHero`, `uncontained`, `fullScreen` | `hero` | Material 3 carousel arrangement (`setPreset(MaskedCarouselView.Preset)`) |
| `parchment_preferredCardWidth` | dimension | `180dp` | Preferred large-card main-axis extent for `multiBrowse` and `uncontained` presets (`setPreferredCardWidth(int)`) |
| `parchment_cardCornerRadius` | dimension | `0dp` | Sets the card radius (`setCardCornerRadius(float)`). With a positive radius, the [carousel masking policy](#masked-photo-carousels) selects a shader or outline. |
| `parchment_cellSpacing` | dimension | `0dp` | Resting spacing between carousel cards |

**Java-only `MaskedCarouselView` options.** Vertical scrolling
(`setVertical(boolean)`), circular wraparound (`setCircularScroll(boolean)`),
inner mask parallax (`setItemMaskParallaxFactor(float)`), tap-to-focus
(`setTapToFocusEnabled(boolean)`), focal snapping (`setFocalSnapEnabled(boolean)`),
mask progress callbacks (`setOnCarouselItemMaskListener(...)`), and toggling
API 33+ AGSL shader masking (`setHardwareShaderMaskingEnabled(boolean)`) are
configured in code rather than XML attributes; `MaskedCarouselView` does not
parse `parchment_orientation`, `parchment_isCircularScroll`, or
`parchment_snapToPosition`.

**`CarouselIndicatorView` attributes.** [Masked photo carousels](#masked-photo-carousels)

| Attribute | Type | Default | Description |
|-----------|------|---------|-------------|
| `parchment_indicatorStyle` | `worm`, `expandingPill`, `scrollingDots`, `segmentedBar` | `worm` | Visual style (`setStyle(CarouselIndicatorView.Style)`) |
| `parchment_indicatorActiveColor` | color | `#FF1C1B1F` | Active dot, pill, or filled bar segment color (`setActiveColor(int)`) |
| `parchment_indicatorInactiveColor` | color | `#4D1C1B1F` | Inactive dot or unfilled bar track color (`setInactiveColor(int)`) |
| `parchment_indicatorDotSize` | dimension | `8dp` | Positive dot diameter / bar height (`setDotDiameterPx(float)`) |
| `parchment_indicatorDotSpacing` | dimension | `8dp` | Nonnegative gap between indicators (`setDotSpacingPx(float)`) |
| `parchment_indicatorPillWidthMultiplier` | float | `2.5` | Width multiplier (`>= 1.0`) for `expandingPill` active pills (`setPillWidthMultiplier(float)`) |
| `parchment_indicatorMaxVisibleDots` | integer | `7` | Bounded sliding-window dot count for `scrollingDots`, clamped to `5..9` (`setMaxVisibleDots(int)`) |
| `parchment_indicatorCircular` | boolean | `false` | Enables circular wraparound interpolation (`setCircular(boolean)`) |

### Reverse order and start at the end

Native `ListView`, `GridView`, `GridPatternView` and the AndroidX `PatternLayoutManager` expose `setReverseLayout(boolean)` and `setStackFromEnd(boolean)`. Both default to false. `MasonryGridView`, `JustifiedGridView` and `MaskedCarouselView` do not support reversed order or end stacking and ignore `parchment_reverseLayout` and `parchment_stackFromEnd`. In the sample's custom setup, choose **Reverse item order** and **Start at the last item** independently.

| Reverse order | Start at last | Initial anchor for an ordinary finite vertical list |
| --- | --- | --- |
| Off | Off | First row at the padded top |
| On | Off | First row at the padded bottom |
| Off | On | Last row at the padded bottom |
| On | On | Last row at the padded top |

In a horizontal collection, top and bottom become left and right. The final band may contain fewer items than other bands. Reversing the scroll axis preserves real adapter positions, stable IDs and cross-axis lanes. A downward or rightward focus key follows the physical screen. The accessibility forward action advances through adapter order. An explicit `SnapAlignment` still uses physical viewport and cell fractions. Changing either setting starts a fresh layout with the chosen anchor. A saved viewport takes precedence during restoration. If the activity is recreated before its first items arrive, the configured initial anchor still applies when they load. Reapply programmatic options when creating the replacement view or manager.

### Horizontal reading direction

Call `setUseLogicalDirection(true)` on a native list, grid, mosaic or AndroidX pattern manager to follow the horizontal host’s resolved layout direction. Native XML also accepts `parchment_useLogicalDirection="true"`. Enable `android:supportsRtl="true"` in the application manifest. The sample’s **Follow horizontal reading direction** option applies this policy to a custom gallery.

On the development branch, a `ListView` row inherits the list’s direction independently of the order of the rows. For example, in a vertical RTL list the first button of a horizontal `LinearLayout` starts on the right. In a horizontal list that keeps physical order, the buttons can read right to left while the next row still appears to the right. Use relative padding for the buttons. Set an explicit direction on a row to keep its own order.

Keep a wrapping row’s measurement independent of its window attachment. The list can measure it while detached to calculate a center jump, decide whether a clipped row is visible or measure the list’s width. A row can be measured again after attachment without another bind. If you provide [item extents](#lists-with-known-variable-row-sizes), include any change in size caused by the list’s direction.

On the development branch, cards in a `GridView` also inherit the grid’s direction, including in a [parallax background](#paired-parallax). Each card keeps its lane or span. In a vertical grid, a wrapping card that grows from 96 px to 120 px in RTL can move the next row down even if its neighbor stays 108 px tall. A center jump to either card centers the whole row. A horizontal grid uses the widest card in each column. Keep card sizes consistent during detached measurement and display. Give a card an explicit direction if its controls should always keep the same order.

`MaskedCarouselView` follows Android’s resolved horizontal layout direction automatically (starting from the right in RTL) and ignores `parchment_useLogicalDirection`. `MasonryGridView` and `JustifiedGridView` are vertical collections and ignore `parchment_useLogicalDirection`. In RTL, `JustifiedGridView` orders items within each row from right to left while `MasonryGridView` keeps columns ordered from left to right.

On the development branch, cards in both vertical grids inherit the grid’s layout direction even when recycled. For example, a masonry card in the left column puts its start padding on the right in RTL. Use `setPaddingRelative` for insets that follow the caption. A card with an explicit layout direction keeps it.

Cards in `MaskedCarouselView` also inherit direction on the development branch, including after prefetch and display-list warmup. In RTL, the first control in a horizontal `LinearLayout` starts on the right of the full card. Its position is relative to the [full layout](#row-resources), so a narrow preview can hide it.

On the development branch, `GridPatternView` measures tile contents and pinned headings in the grid’s direction. A tile in the left column can put its first button on the right without changing columns. Use `setPaddingRelative` to move the inset with the button. Set the tile’s own layout direction to keep a fixed order. The adapter’s fixed dimensions and `wrap_content` still govern measurement. The pattern defines the tile’s final bounds.

This also applies when negative `parchment_cellSpacing` makes groups overlap. A foreground grid then binds the whole group, including tiles beyond the visible edge. Keep these groups small when tile binding is expensive. With zero or positive spacing the grid can bind just the visible part of a large group. A center or end jump can measure a target before attachment to find the snap position. The grid reuses the binding and resolves inherited RTL content before the first layout.

With logical horizontal order in RTL, adapter position zero begins at the padded right edge and increasing positions run left. A sparse pattern mirrors its scroll-axis coordinates while the contents of each tile retain their normal Android layout. The left D-pad key follows neighbors on the left, and accessibility forward follows adapter order. The end anchor continues to select the final band. Enabling reverse layout as well reverses adapter order a second time. A configured or one-request `SnapAlignment` measures viewport and cell fractions from the right in RTL, and a positive offset moves toward the left. Runtime layout-direction changes retain the visible position and its signed inset. A running seek ends with `INTERRUPTED` when the effective direction flips. The pixel APIs continue to measure a target from the physical padded left and to report positive movement toward the right. Vertical collections and physical-mode horizontal collections retain their existing geometry.

### Align a keyboard-focused shelf control

Call `setFocusAlignment(new SnapAlignment(.5, .5))` on a native collection or an AndroidX pattern manager to center the actual focused descendant along the padded scroll axis. The viewport fraction selects the reading line. The second fraction selects the point on the focused control, which can be a button inside a larger card. The optional signed pixel offset shifts that line. A horizontal host using logical RTL measures from the padded right edge. The collection’s reachable edges limit travel.

Focus movement coalesces within one frame. The collection checks the current keyboard focus after layout, including when its viewport resizes. Touch scrolling and selection keep their existing owners. Pass `null` to clear the focus line and cancel any queued alignment.

If a D-pad move reaches an AndroidX pattern while RecyclerView is still revealing a child, the manager checks the focused button again when scrolling stops. An explicit tile placement, a new scroll from idle or a drag cancels the pending alignment. A smooth scroll to a specific item keeps its own destination.

The **Coastal shelves** sample combines a centered focus line with `ShelfStateStore`. Focus a print’s field-note button, move to another shelf, then re-enter the first. The store restores the card and its button by shelf identity. The focus line aligns the restored button on its own shelf.

### Android TV, Google TV and 10-foot UI

Parchment supports 10-foot Android TV and Google TV interfaces across Android Views (`:library`, `:recyclerview`, `:adpf`, `:layout-compiler`, `:lint`, `:parchment-coroutines`) and Jetpack Compose ([Parchment Native Compose](../compose-native/README.md#android-tv-google-tv-and-10-foot-ui) and [Parchment Compose](../compose/README.md#android-tv-focus-and-playback)) with zero `androidx.leanback` runtime dependency.

**Leanback and Google TV manifest.** To support mobile and TV in one APK, follow the [sample manifest](../sample/src/main/AndroidManifest.xml). Declare `android.software.leanback`, `android.hardware.touchscreen` and `android.hardware.gamepad` as optional features (`android:required="false"`). Register `android.intent.category.LEANBACK_LAUNCHER` on the launcher activity and set `android:banner="@drawable/tv_banner"` on `<application>`. The sample supplies density-specific PNGs for API 21–23 (including a [320 × 180 px xhdpi banner](../sample/src/main/res/drawable-xhdpi/tv_banner.png)) and a [160dp × 90dp vector](../sample/src/main/res/drawable-anydpi-v24/tv_banner.xml) for API 24+.

Keep interactive rails and chrome inside the 5% TV overscan safe zone (`48dp` horizontal and `27dp` vertical padding). When `android.software.leanback` appears in the merged manifest, the embedded `ParchmentTvBlocksDescendants` [Lint check](../lint/README.md) flags `android:descendantFocusability="blocksDescendants"` and `setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)` on collection hosts.

**10-foot browse shelves.** In Views, nest horizontal Parchment `ListView` rails inside a vertical Parchment `ListView`. Share cards across rails with `SharedRowPool` and persist each rail’s scroll offset and focused control with `ShelfStateStore`. Use `bind(key, shelf, adapter, true)` to preserve detached typed scrap across compatible adapters.

Give each card or its control a focusable target (`android:focusable="true"`) and a visible focus state. Call `setFocusAlignment(SnapAlignment.keyline(0.16, 0))` to align the focused child’s center at the 16% keyline. In a [Compose View host](../compose/README.md#android-tv-focus-and-playback), set `controller.focusAlignment` and use `controller.useLogicalDirection = true` on shelf controllers for logical RTL order.

`AbstractAdapterView` defaults to `ViewGroup.FOCUS_AFTER_DESCENDANTS` when XML omits `android:descendantFocusability`. `FocusKeylineController` uses untransformed bounds and accounts for pinned headings. Adjacent off-screen focus moves scroll incrementally with `90 ms` repeat throttling. On AndroidX `RecyclerView`, `PatternLayoutManager` supports smooth pivot focus scrolling, pinned-header clearance, bounded multi-viewport `onFocusSearchFailed` and configuration-change focus restoration.

In [native Compose](../compose-native/README.md#android-tv-google-tv-and-10-foot-ui), `LazyParchmentShelf` already installs `Modifier.parchmentTvFocusGroup()` to remember the last focused card by stable key. All seven lazy hosts pin focused items via `LazyLayoutPinnableItem` and clip only along the scroll axis to preserve cross-axis focus halos. Provide `ParchmentPivotBringIntoViewSpec` through `LocalBringIntoViewSpec` for a shared pivot (default `0.3f`) that accounts for sticky headers and `contentPadding`. For per-card alignment, use `Modifier.parchmentFocusToAlign()` on its own. Combining both strategies can request two scrolls to different offsets.

**10-foot 3D spatial motion, card decks, and Material 3 carousels.** All seven 3D `SpatialMotionPolicy` presets in `CardTransformPresets` (such as `CardTransformPresets.coverFlow3D()`) center focused cards in non-touch mode using untransformed bounds and boost the focused child's Z-order cleanly below pinned headings. `CardDeckTouchController` enables keyboard and gamepad deck control by default via `setKeyboardControlEnabled(true)` (`isKeyboardControlEnabled()`): D-pad arrows along `allowedDirections` and `KEYCODE_BUTTON_X` trigger full spring-flight dismissals with navigation sound, `KEYCODE_BUTTON_B` and `KEYCODE_DEL` invoke `undoLastDismiss()` only when `canUndo()` without swallowing `KEYCODE_BACK`, and View focus transfers smoothly to the promoted top card across dismiss, undo, and `bringToFront()`. On `MaskedCarouselView`, D-pad navigation opens cropped preview cards to full focal width across all five presets (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, `FULL_SCREEN`) and shortest-path circular seams, syncs horizontal RTL with `ScrollDirectionManager`, and pairs with `CarouselAutoPlayController.setPauseOnFocus(true)` (default `true`) plus spoken-service Android TV TalkBack detection (`FEEDBACK_SPOKEN` alongside `isTouchExplorationEnabled()`). In `:parchment-compose-native`, `Modifier.parchmentSpatialMotion(..., clipShape = ...)` evaluates each card once per frame (`SpatialMotionFrameCache`) with focused Z-order boost and culled-card focus exclusion, `LazyParchmentCardDeck(..., cardShape = ...)` blocks focus on buried slots (`depth > 0`) and supports D-pad/gamepad dismiss and undo, `ParchmentCarouselOptions(focusToFocus = true)` opens focused preview cards across all five presets alongside `Modifier.parchmentAutoPlayFocusPause()`, `Modifier.parchmentFocusToAlign()` aligns focused items on demand, and `Modifier.parchmentPlaybackFocusTarget()` drives TV focus-aware playback.

```java
shelf.setFocusAlignment(SnapAlignment.keyline(0.16, 0));
shelves.bind(railId, shelf, railAdapter, true);

deck.setKeyboardControlEnabled(true);
autoPlay.setPauseOnFocus(true);

final PlaybackFocusConfig tvPlayback =
        new PlaybackFocusConfig.Builder().preferFocusedItem(true).build();
```

**Gamepads, controllers, and confirm keys.** Native collections handle `KEYCODE_DPAD_CENTER`, `KEYCODE_ENTER`, `KEYCODE_NUMPAD_ENTER`, and `KEYCODE_BUTTON_A` for press state, long-press (`onLongClick` with `HapticFeedbackConstants.LONG_PRESS`), and click (`onClick` with `SoundEffectConstants.CLICK`) when no clickable child consumes the key. `KEYCODE_BUTTON_L1`, `KEYCODE_BUTTON_R1`, `KEYCODE_CHANNEL_UP`, and `KEYCODE_CHANNEL_DOWN` jump pages alongside `PAGE_UP`, `PAGE_DOWN`, `MOVE_HOME`, and `MOVE_END`. `GenericScrollInput` handles `SOURCE_JOYSTICK` and `SOURCE_GAMEPAD` `ACTION_MOVE` streams: `AXIS_HAT_X`/`AXIS_HAT_Y` with `25 ms` bidirectional D-pad deduplication, left-stick `AXIS_X`/`AXIS_Y` with `MotionRange.getFlat()` Schmitt-trigger hysteresis (`0.55` engage / `0.32` release floor, `1.25f` dominant-axis ratio) and `360 ms`/`120 ms` repeat cadence cancelled on neutral return, window focus loss, or detach, and `AXIS_LTRIGGER`/`AXIS_RTRIGGER`/`AXIS_BRAKE`/`AXIS_GAS` (`0.65`/`0.30` Schmitt gate) for page jumps. `KEYCODE_BUTTON_B` cancels active multi-select on the collection or undoes card-deck dismissals without consuming `BUTTON_B` when inactive. Non-touch fallbacks extend across `ItemGestures` (confirm long-press reorder + `AbstractAdapterView.moveItem(from, to)`), `DragRangeSelectController` (D-pad range updates), `GridPinchZoomController` (focused-item tier anchoring), and `CollapsingChromeTracker` (debounced D-pad header snapping). For media feeds, `ActivePlaybackFocusController` defaults to `PlaybackFocusConfig.Builder.preferFocusedItem(true)` so non-touch focus selects the active trailer or preview while still respecting `dwellMillis`; Kotlin callers can collect it via `activePlaybackFocus()` and bound event buffers with `workingRangeEvents(capacity, onBufferOverflow)` in [`:parchment-coroutines`](../coroutines/README.md).

**Navigation sound effects and TV performance.** Directional D-pad, page/boundary, and joystick moves automatically emit platform `SoundEffectConstants` (using API 31+ `getConstantForFocusDirection(direction, repeating)` and remaining silent on boundary no-ops). `HapticDetentController` honors the real boolean result of `performHapticFeedback()`, and Compose Native adds `ParchmentHapticDetentConfig(soundFallbackEnabled = true)` to fall back to `View.playSoundEffect` on vibrator-less TVs (short-circuiting completely on silent TVs when disabled). For low-bandwidth Mali-G31 and 4K Android TV GPUs, `AbstractAdapterView` uses a `saveLayer`-free clipped `PorterDuff.Mode.SRC_OVER` overlay fast path for `CarouselWindow` and `clipToOutline` rounded-rect cards (matching `:parchment-compose-native`'s `clipShape` / `cardShape` `BlendMode.SrcOver` fast path) and skips specular sheen under `ThermalGovernor.Tier.SEVERE`. `FrameRateController` tracks `Display.Mode.getModeId()` (API 23+) so HDMI `24/50/60 Hz` Match Content Frame Rate switches invalidate refresh-rate caches cleanly without `onConfigurationChanged`, clamps votes to `<= display.getRefreshRate()`, and avoids voting `FRAME_RATE_CATEGORY_HIGH` on fixed-rate TVs. `ThermalGovernor` uses event-driven `PowerManager.addThermalStatusListener` (API 29+), `:adpf`'s `AdpfWorkloadHintSink` splits CPU and GPU HAL circuit breakers so Power HALs rejecting GPU hints downgrade cleanly to CPU-only hints and release idle native sessions immediately on `RESULT_PIPE` or dual `RESULT_NOT_SUPPORTED`, and [`:layout-compiler`](../layout-compiler/README.md) compiles TV XML attributes (`focusableInTouchMode`, `descendantFocusability`, `nextFocus*`, `stateListAnimator`, `longClickable`, `addStatesFromChildren`, `scaleX`/`scaleY`, `transformPivotX`/`transformPivotY`, and `@bool/...` resource references) directly into zero-reflection `TypedViewFactory` classes.

## Snapping

`parchment_snapToPosition="true"` settles the nearest cell on `parchment_snapPosition`
after a drag or fling. Snapping applies to `ListView`, `GridView` and
`GridPatternView`; `MasonryGridView`, `JustifiedGridView` and
`MaskedCarouselView` are finite, free-scrolling collections that do not parse
snap attributes or expose `setSnapAlignment`. With `start` or `end` that
includes the last or first cell:
the content can be dragged until the last cell sits at the start edge, leaving the
rest of the view empty, which is what lets `parchment_selectOnSnap` select that
cell. `parchment_scrollWithinContent="true"` keeps the content inside the view
instead: the first cell never moves inside the start edge and the last never
moves inside the end edge, so with `start` the last cell stops with its end at
the view's end, with `end` the first cell stops with its start at the view's
start, and with `center` both hold. Content shorter than the view does not
scroll and sits at the snap position: at the start, at the end, or centred. The
content then rests either on a cell at the snap position or at one of those two
ends, whichever is nearer, so a drag, fling, page, tap or `setSelection` that
runs into an end stops there even when the cells do not divide the view evenly; a cell larger
than the view is the exception and rests at its snap point, as under `onScreen`.
At an end, `parchment_selectOnSnap` selects the cell that would have snapped
there: the nearest of the cells the bound holds short of their snap point.
`onScreen` already keeps the content inside the view and circular scrolling has
no ends, so the attribute changes nothing under either.

Finite native `ListView`, `GridView` and `GridPatternView` accept a reading line
through `setSnapAlignment`. Installing a line enables snapping, including on a
free-scrolling host. This places a cell's center six pixels
past the first quarter of the padded viewport.

```java
gallery.setSnapAlignment(new SnapAlignment(0.25, 0.5, 6));
```

Import `mobi.parchment.widget.adapterview.SnapAlignment`. Common alignments are available as `SnapAlignment.START`, `SnapAlignment.CENTER`, `SnapAlignment.END`, `SnapAlignment.keyline(viewportFraction, offsetPx)` (centering a cell on a viewport keyline), and `SnapAlignment.forHinge(hinge, hostWidthPx, hostHeightPx)` (centering inside the active pane around a [foldable hinge](#foldable-hinges-and-multi-pane-grids)). The first fraction
selects a point in the viewport and the second selects a point in the cell.
Both accept values from 0 through 1. The optional signed offset is in pixels.
By default, a positive offset moves the cell toward the bottom or right in
either layout direction; on a horizontal host with
`parchment_useLogicalDirection="true"` in RTL, fractions and positive offsets
run from right to left. Placement truncates the difference between the two fractional
distances toward zero, then adds the leading padding and the offset.
For a 340 px vertical viewport with 12/28 px padding and an 80 px cell, the
example places the top at 53 px. A resized viewport resolves the fractions again.

A grid aligns the whole row or column. A patterned grid aligns the full group,
including when the tapped or selected tile starts inside that group. An extreme
offset leaves at least one pixel of a nonempty target in the padded viewport.
`parchment_scrollWithinContent` also applies the content bounds and keeps an
underfilled strip wholly inside the viewport. Pass `null` to return to the configured snap
rule. Circular hosts accept a custom line when `parchment_alignCircularItems` is enabled. A paired foreground with
`ParallaxOptions.Alignment.SNAP` projects these fractions into each plane's own
viewport. The explicit paired alignments use their own reading lines.


For a circular gallery that settles its first and last prints on the same
padded center line, use the settings from the **Circular scroll** example.

```xml
parchment:parchment_isCircularScroll="true"
parchment:parchment_alignCircularItems="true"
parchment:parchment_snapToPosition="true"
parchment:parchment_snapPosition="center"
```

With the opt-in, `start`, `center`, `end`, or a custom `SnapAlignment`
applies across the seam. Selections, item IDs and accessibility rows refer to
the original finite adapter. A short collection can leave space at the edges.
The default circular behavior uses the minimum movement to reveal the item.

`parchment_selectOnSnap` selects the cell a snap lands on. Under `onScreen`,
every cell fully inside the view is at the snap
position, so a stop selects only when one cell alone is there: the cell pushed
against an end, or the only cell that fits the view. A tap's selection otherwise
stands.

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_snapToPosition="true"
    parchment:parchment_snapPosition="start"
    parchment:parchment_scrollWithinContent="true" />
```

**Magnetic capture, fling caps, tap-to-snap, and settle bounds.** Fine-tune snap feel on any native collection in Java:

- **Magnetic snap capture:** Call `setMagneticSnapPolicy(new MagneticSnapPolicy(captureRadiusPx, escapeVelocityPxPerSec))` (`getMagneticSnapPolicy()`, `null` by default) to softly pull a projected landing onto a nearby snap candidate when it falls within `captureRadiusPx` (inclusive) at or below `escapeVelocityPxPerSec` without reversing fling direction; faster flings escape cleanly into free scrolling.
- **Snap fling travel cap:** Call `setMaxFlingItems(maxItems)` (`getMaxFlingItems()`, `0` for unbounded) to cap a single snap fling to at most `maxItems` cells from the snap-nearest cell without switching to ViewPager mode.
- **Tap-to-snap:** Call `setTapToSnapEnabled(true)` (`isTapToSnapEnabled()`, `false` by default) to smoothly align a tapped off-alignment visible item onto the configured reading line.
- **Maximum settle duration:** Call `setMaxSnapDurationMillis(durationMillis)` (`getMaxSnapDurationMillis()`) to bound snap-settling animations within `[ScrollAnimator.MIN_SETTLE_DURATION_MS, ScrollAnimator.MAX_SETTLE_DURATION_MS]` (`50..1000 ms`, default `500 ms`).

### Haptic detents

Enable opt-in, velocity-aware tactile feedback on any native collection with `setHapticDetentConfig(HapticDetentConfig)` (read via `getHapticDetentConfig()`; `null` or `HapticDetentConfig.disabled()` turns haptics off). Detents are cooldown-throttled (`DEFAULT_MIN_INTERVAL_MS = 28L`) and tick detents are automatically suppressed above `DEFAULT_MAX_VELOCITY_PX_PER_SEC` (`4500f` px/s) so fast flings never buzz continuously.

```java
final HapticDetentConfig haptics =
        new HapticDetentConfig.Builder()
                .setMinIntervalMs(28L)
                .setMaxVelocityPxPerSec(4500f)
                .setSnapTickEnabled(true)
                .setScrubTickEnabled(true)
                .setGestureDetentsEnabled(true)
                .build();
listView.setHapticDetentConfig(haptics);
```

`HapticDetentConfig.defaults()` enables all three categories (`SNAP_TICK`, `SCRUB_TICK`, and gesture detents: `DRAG_START`, `SWIPE_THRESHOLD`, `CONFIRM`, `REJECT`). Installing a config on a collection automatically drives snap crossings, drag-and-swipe gestures, `DragRangeSelectController` lasso ticks, and any `SectionScrubber` paired via `setHapticHost(collection)`. For custom widgets, instantiate `HapticDetentController(config)` directly and invoke `trigger(view, HapticDetentType, velocityPxPerSec)` (or `trigger(view, type)` and `reset()`); the controller maps each semantic `HapticDetentType` onto the richest platform `HapticFeedbackConstants` available from API 21 through API 34+ (`SEGMENT_TICK`, `SEGMENT_FREQUENT_TICK`, `GESTURE_THRESHOLD_ACTIVATE`, `GESTURE_START`, `CONFIRM`, `REJECT`, and legacy fallbacks).

## Paging

For data loading, see [Paging 3 with Views, hosted adapters and native Compose](guides/paging3.md). The app supplies the AndroidX Paging dependency. The [offline checks](../checks/paging/README.md) cover placeholders, retries, scroll anchors and a SQLite `RemoteMediator`. The sections below cover screen navigation and scrolling by page.

### Fragment pages and tabs

For a photo strip or magazine spread, Parchment pages the adapter's views by
cell or by viewport. For sibling screens such as Albums and Favorites, put
an AndroidX `ViewPager2` in the host activity or fragment. A
`FragmentStateAdapter` creates each screen fragment and manages its saved
state as pages leave and return. Each page can contain its own Parchment
collection. Give the collection a view ID so Android can restore its view
state. If pages can move or disappear, implement both `getItemId(position)`
and `containsItem(id)` using stable screen IDs. [AndroidX fragment adapter](https://developer.android.com/reference/androidx/viewpager2/adapter/FragmentStateAdapter)

To show tabs, install the pager adapter, then attach a Material
`TabLayoutMediator` that gives each tab its screen title. Detach the mediator
when the host fragment destroys its view. This keeps swipes and tab selection
in sync through the pager and lets the collection manage scrolling within
each screen. [Android tab and swipe example](https://developer.android.com/guide/navigation/navigation-swipe-view-2) · [Mediator lifecycle](https://developer.android.com/reference/com/google/android/material/tabs/TabLayoutMediator)

### Paging through adapter cells

`parchment_isViewPager="true"` turns a completed gesture into a page, however
far the finger travelled. `parchment_viewPagerInterval` says how far a page is,
and it carries two kinds of value in the way `layout_width` carries a dimension
plus `match_parent`:

```xml
<!-- Magazine spread: advance every cell that fits the viewport whole.
     This is the default, so the attribute can be left out entirely. -->
<mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_isViewPager="true"
    parchment:parchment_viewPagerInterval="viewport" />

<!-- Carousel: advance exactly one cell, whatever else is on screen. -->
<mobi.parchment.widget.adapterview.listview.ListView
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_isViewPager="true"
    parchment:parchment_viewPagerInterval="1" />
```

Viewport paging adapts to the screen with no configuration: three cells on a
tablet, one on a phone, and a cell larger than the viewport is one page on its
own. A page is the run of cells that fit the viewport whole from wherever the
nearest cell settles, so a partial cell at the edge is not counted this page
and is the first cell of the next one. The last page is short rather than
running off the end.

An interval of `N` ignores what fits and advances N cells from the cell nearest
the snap position, measured from each cell's own start, so cells of different
sizes still land on a cell boundary. Both modes wrap when
`parchment_isCircularScroll` is on and stop at the adapter's ends when it is
not.

### Lists with known variable row sizes

An adapter can implement `mobi.parchment.widget.adapterview.listview.ItemExtentProvider`
when it can determine each row's exact scroll-axis measurement from its data and
the current viewport. Return pixels excluding cell spacing. Return zero for an
unknown extent. An adapter with one uniform extent can use `FixedItemExtentProvider`
to avoid building an index.

The first disjoint pixel scroll lazily materializes metadata into a run-length
compressed B+ SumTree up to the reached pixel offset (or queries
`getItemExtentPrefix` directly when implemented), scaling past 1,000,000 rows
without allocating an upfront per-row array. Warm lookups locate the destination
window in logarithmic time and bind only the visible rows. Non-structural range
updates (`notifyItemRangeChanged`) refresh only the affected materialized rows,
and sparse measured size disagreements patch a residual-delta SumTree in place
with bounded re-seek instead of replaying skipped rows. Negative spacing,
unavailable or structurally invalid prefixes, and repeatedly contradictory
providers fall back cleanly to measured scrolling and bounded measured recovery.
Structural changes, adapter replacement, child layout requests, and size,
padding, measure-spec, layout-direction or configuration changes invalidate or
rebuild the index as needed. If offscreen size metadata changes independently,
update the provider's `getItemExtentGeneration()` token before the next scroll.
