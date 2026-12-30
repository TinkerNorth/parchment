## Choose between Views and Compose

- **Kotlin with Views.** Call Parchment’s Java API directly from Kotlin. [Stage the core locally](/next/guides/start/#test-a-feature-from-your-own-app) to [build a grid](/next/guides/grid/#kotlin). To keep an existing RecyclerView adapter, [use the optional bridge](/next/guides/bridge/).
- **Compose interop.** Keep your `android.widget.Adapter` and choose one of [eight AndroidView hosts](../../compose/README.md). Start with the shelf below. The same library covers lists, fixed and pattern grids, masonry, justified rows, a masked carousel and paired parallax.
- **Native Compose.** Explore [Parchment Native Compose](/next/guides/compose-native/) (`:parchment-compose-native`) for pure `LazyLayout` collections backed by Parchment’s 64-bit scroll engine and 3D spatial solvers. To compare composable children side by side with Android views, [run the internal comparison gallery](./README.md#run-the-gallery) from the development test APK. Choose a layout and switch between Views and Compose to [compare the same prints](./README.md#compare-the-same-prints). Each switch returns to the first print. In a narrow window, find **5 prints** below **Views** and **Compose**. In a short window, scroll the controls to reach the layout picker or hint without moving the prints.
- **Coroutines with Views.** [Collect `viewportStates` or wait for a scroll](../../coroutines/README.md) in the [Coroutines guide](/next/guides/coroutines/) without adding Compose. Cancelling `awaitSmoothScrollToPosition` stops the wait. An accepted scroll can continue.
- **Paging.** Run the [optional Paging test](../../checks/paging/README.md) to see a placeholder become a clickable row and retry a failed load.
- **Version alignment.** Inspect [parchment-bom](../../bom/build.gradle.kts) for the constraints-only BOM platform aligning published Parchment modules.

{{jetpack}}

## Check the Kotlin libraries

The three Kotlin companion libraries are source projects in the [pinned {{nextLabel}} checkout](/next/guides/start/#run-the-matching-app). Parchment {{stable}} has no published Compose artifact. Within the standalone `examples/compose` build, use `implementation(project(":parchment-compose"))` for an AndroidView host, `implementation(project(":parchment-compose-native"))` for pure Compose `LazyLayout` collections, or `implementation(project(":parchment-coroutines"))` for a View with Flow and suspend functions.

To check the AndroidView Compose and coroutines libraries without a device, use Python 3.11 or later and JDK 21 with `javap`. Set `ANDROID_HOME` to an SDK with platforms 37.0 and 37.1. Run this command in Bash from the repository root.

```sh
python3 -B scripts/verify_compose_consumer.py
```

Expect six Android library builds. Each row runs once with Gradle module metadata and once with Maven POMs alone for the staged Parchment libraries.

| Library    | Kotlin setup              | Compile SDK | Minimum API |
| ---------- | ------------------------- | ----------- | ----------- |
| Compose    | Compose plugin {{kotlin}} | 37.1        | 24          |
| Coroutines | Built into AGP {{agp}}    | 37.0        | 21          |
| Coroutines | Kotlin plugin {{kotlin}}  | 37.0        | 21          |

With the Android Gradle plugin (AGP) defaults, the [plain Kotlin client](../../coroutines/README.md#compile-a-plain-android-consumer) resolves Kotlin standard library {{coroutinesStdlib}}. The other two configurations resolve {{kotlin}}. Only the [Compose builds](../../compose/README.md#verify-the-private-android-consumer) require Compose UI. For isolated `:parchment-compose-native` archive and stability checks, see [Parchment Native Compose](/next/guides/compose-native/#verification-and-compose-stability-metrics).

The script checks the archives, dependencies and compiled calls, then removes the temporary Maven repository. Minimum API comes from each library manifest.

## Run the Compose Showcase

Follow the [pinned {{nextLabel}} checkout](/next/guides/start/#run-the-matching-app) through `git checkout --detach`. Open the [Compose Showcase](./README.md#run-the-showcase) in [examples/compose/showcase/](./showcase/) to compare the three engines.

{{showcase}}

## Use an Android carousel in Compose

To keep your Android adapter, open the [development gallery](./README.md#run-the-gallery) and select **Masked carousel** and **Views**. Swipe to open the preview. The window reveals more of the same full-width card. In a right-to-left layout, the next print starts on the left. Choose **Compose** to try the experimental renderer with composable cards.

Start with the [Kotlin Covers example](../../compose/README.md#masked-carousels). Keep the adapter and carousel ID stable across recompositions. Pass them to `ParchmentCarousel` with a `CarouselStyle`, the store from `rememberShelfStateStore()` and a modifier that bounds the strip. The style takes pixels. In [GalleryActivity.kt](./src/androidTest/java/mobi/parchment/compose/GalleryActivity.kt), `CarouselPrints` uses the current density to convert a preferred width of 180 dp and a corner radius of 12 dp.

If a card loads a thumbnail, cancel the previous request in `RowLifecycle.onRowUnbound()`. Dispose of the card’s own resources in `onRowReleased()`. A list and carousel using the same Android `Context` instance can [share compatible cards](../../docs/USAGE.md#row-resources) through `SharedRowPoolProvider`.

View hosts have prefetching off by default. To [prefetch one adjacent item](../../compose/README.md#controllers-item-callbacks-and-prefetch), set `controller.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)`. Assign `null` or `ParchmentHostPrefetchConfig.Disabled` to cancel active preparations.

With the gallery test APK installed and one device connected, run the [three AndroidView host checks](./src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt) in Bash.

```sh
adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
```

Expect `OK (3 tests)`. In a 96 px strip, switching from `HERO` to `MULTI_BROWSE` changes a 64 px card and a 32 px preview into two 36 px cards and a 24 px preview. The tests also check invalid dimensions, mask settings, a single card and observer removal.

## Try the carousel with a keyboard

1. [Open the development gallery](./README.md#run-the-gallery) and select **Masked carousel** and **Compose**. Even at double text size, the [layout picker](./README.md#compare-the-same-prints) should show the full name beside the arrow in a 320 dp window.
2. Tab to **5 prints**. Check it with Space or D-pad Center. Press Tab again to focus **Print 01**.
3. Press Right four times. Follow the white outline to **Print 05**. Each focused print appears at full width.
4. Press Left four times to return. In a right-to-left layout, reverse the arrows. Tab and Shift+Tab follow album order and can leave the strip at either end.

The screenshot shows a 320 dp strip on an API 35 phone emulator at normal text size. Only a slice of Print 04 remains visible. Wider windows can show several full prints at once.

![A white focus outline surrounds blue Print 05. A narrow slice of orange Print 04 remains on the left.](/screens/compose-carousel-focus.png)

The [native carousel example](./README.md#a-native-carousel-frame) also supports scrolling by index. In a Compose test, use `ScrollToIndex` with 4 to reveal Print 05 or 0 for Print 01. Android accessibility services can scroll forward and backward by viewport. Check spoken feedback separately with a screen reader.

## Check the gallery on Android TV

Repeat the [keyboard exercise](/next/guides/compose/#try-the-carousel-with-a-keyboard) on an Android TV emulator running API 36 at double text size. Press Tab to enter the carousel, then press Right on the D-pad. Check that **Print 02** stays at full width after you release the key. Continue to **Print 05** and back. Reverse the arrows in a right-to-left layout.

On a wide TV, **Print 02** may already be fully visible. The [gallery tests](./src/androidTest/java/mobi/parchment/compose/GalleryComparisonTest.kt) use a 320 dp strip for the D-pad check. They also compare **Views** and **Compose** in both reading directions.

- **Masked carousel.** In a test, size the strip to show four full prints and one preview. Call `scrollToPosition(4)` in Views or use `ScrollToIndex` with 4 in Compose. The preview opens to show all of **Print 05**. Request index 0 to return to **Print 01**.
- **Horizontal shelf.** Leave **5 prints** checked. When all five fit with room to spare, both renderers center the group with **Print 01** on the left.

The [nested list tests](./src/androidTest/java/mobi/parchment/compose/NestedVerticalListTest.kt) hide and restore the status bar on phone emulators running API 28 and 35. On the API 36 TV emulator with no status bar, they remove and restore 37 px of top padding. One test keeps the same row selected and 17 px clipped from the first visible row. In the drag test, three 48 px moves scroll the list exactly 144 px.

Check the remote and screen reader separately on a physical TV.

## Compare masonry after scrolling

Install the [gallery test APK](./README.md#run-the-gallery) from the pinned checkout. Keep `-S` in the [direct launch command](./README.md#open-the-masonry-comparison) to stop the app first and clear previous choices. Use `--es scene masonry-compose` for **Compose** or `--es scene masonry-views` for **Views**. Both open **Masonry grid** at **Print 01** with all 48 prints.

1. Start in **Compose**. Leave **5 prints** unchecked.
2. Give the grid about 320 dp of space for two columns. **Print 01** starts on the left. **Print 03** fits under the shorter **Print 02** on the right.
3. Switch to **Views**. The same prints start in the same columns, even in a right-to-left (RTL) layout. Captions follow the reading direction.

![The Android gallery in Compose mode shows teal Print 01 on the left and rust Print 02 above purple Print 03 on the right.](/screens/compose-masonry.png)

To launch by URI, keep the explicit activity and replace the scene extra with `-a android.intent.action.VIEW -d parchment://gallery/masonry-compose`. The [launch tests](./src/androidTest/java/mobi/parchment/compose/GalleryLaunchTest.kt) check both forms and the first teal pixel on **Print 01**. A fresh launch opens **Pattern grid** in **Views** if the scene is missing, unknown or supplied both ways. Rotate the device after changing the layout, renderer or **5 prints** setting. The gallery keeps your choices.

Switching renderers resets the album. To [compare the same scroll positions](./README.md#compare-scrolled-masonry), run this command in Bash with one Android device connected.

```sh
adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
```

Expect `OK (3 tests)`. Both renderers scroll 17 pixels, reverse and jump to **Print 33** with 13 pixels cropped from its top. Changing direction keeps that print in its column. The tests also check the exact edge where **Print 04** enters a shorter grid.

Run the [four Android accessibility service checks](./README.md#scroll-masonry-with-android-accessibility-actions) in [MasonryAccessibilityTest.kt](./src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt) for Views and Compose in both reading directions. Scrolling forward reveals **Print 05** beside **Print 04** and scrolling back restores **Print 01** and **Print 02**. Each stop checks one visible Android caption node covering its print’s center. At **Print 48**, the forward action is unavailable. Check spoken labels and focus order separately with a screen reader.

The [masonry resize checks](./README.md#resize-a-masonry-window) start with **Print 33** cropped by 13 pixels at the top. Widening the grid by one pixel adds a second column. Views and Compose keep the same crop as the grid widens and narrows again.

## Scroll justified rows

Choose **Justified rows** in the [gallery](./README.md#run-the-gallery) and leave **5 prints** unchecked. In a right-to-left (RTL) layout, **Print 01** starts on the right.

Run the [scroll comparison](./README.md#scroll-justified-rows) to replay the same moves in Views and Compose in both reading directions. Expect `OK (1 test)`. The [device test](./src/androidTest/java/mobi/parchment/compose/ScrolledJustifiedTest.kt) uses a 320 × 128 dp window.

1. The test scrolls 17 pixels and back, then jumps to **Print 33** with 13 pixels cropped from the top.
2. Scroll back 13 pixels to align the row with the top edge. Only **Prints 32 and 33** fit. Scroll back one pixel to see the bottom edge of **Prints 29–31**. From the same alignment, scrolling forward one pixel shows the top edge of **Prints 34–36**. The inset artwork is still below the window.
3. The test scrolls 12 more pixels to restore the original crop on **Print 33**, then jumps to the end.

**Print 48** sits alone in the last row. It aligns with the left edge in a left-to-right layout and the right edge in RTL. Another forward scroll leaves it in place. Jumping back to **Print 01** restores the first row.

## Restore a mosaic after loading

The [vertical mosaic example](./README.md#restoring-a-mosaic-anchor) uses an internal API. Start with a keyed snapshot and call `submit(null)` while tiles load. Submit an empty snapshot only when you know the result is empty.

The [reattachment tests](./src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicMutationTest.kt) start with 13 px clipped from the top of the third tile. Detach the host, submit the loading state, then submit the reordered tiles. When the host returns, the same tile is second with 13 px still clipped. Repeat with an empty snapshot in place of the loading state. The first tile in the new order starts at the top.

## Check the sparse mosaic workload

The private trial compares the layout work needed to show one tile. All four renderers use the [same 262,144 tiles](./src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview/SparseTiles.kt). Only one tile intersects the 96 × 48 px window. Each [renderer](./src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview/SparseWorkload.kt) starts at the top, jumps to position 64,037 with 13 px clipped from the top, returns to the start and restores the same tile and clipped edge.

- `View` uses an Android pattern grid. `AndroidView` hosts the same grid in Compose.
- `groups` uses a Compose `LazyColumn` that measures all 64 tiles in a visible group. The experimental `items` layout measures the one tile in view.

The [Android test](./src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/SparseMosaicTest.kt) checks the tile ID, full bounds and every pixel in a software bitmap at all four stops. To check the actual window, [build and inspect the release APK](../../checks/mosaic-trial/README.md#build-and-inspect) and [run each renderer](../../checks/mosaic-trial/README.md#run-one-renderer) on API 31 or later. Run [PixelCopy](../../checks/mosaic-trial/README.md#check-the-window) separately to keep its drawing and readback out of [frame telemetry](../../checks/mosaic-trial/README.md#capture-a-scripted-navigation-pass).

To inspect the [launch order](../../checks/mosaic-trial/README.md#plan-a-balanced-telemetry-session) without a device, follow the [pinned {{nextLabel}} checkout](/next/guides/start/#run-the-matching-app) through `git checkout --detach`. Run this command from the repository root with Python 3.11 or later. It creates `plan.jsonl` and refuses to overwrite it.

```sh
python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl
```

Open the file. Its 96 rows schedule 64 measurements and 32 warm-up launches called primers. Each renderer gets four cold and four warm measurements per display rate. A warm measurement reuses its primer’s process. This command only writes the plan.

To [check a continuous recording](../../checks/mosaic-trial/README.md#check-a-continuous-recording), follow the linked recording protocol and freeze the inputs in a new private directory before the first launch. Supply a live capture harness to record events as they happen. The checker runs offline. Keep the raw logs private.

Before recording, read the [device checklist](/next/guides/compose/#check-the-assigned-device-before-recording), [optional receipt instructions](/next/guides/compose/#check-the-preflight-receipts-offline) and [display history review](/next/guides/compose/#review-display-history-separately). The recording protocol uses the same three headings.

The full check expects the API 35 log format for Android user 0. Run it with `--processes` to verify each launch, its process, clocks and frames. The [timing check](../../checks/mosaic-trial/README.md#check-the-launch-and-telemetry-delay) verifies that the launch command and the 160 ms wait for frame reports could both finish before the process snapshot.

The journal alone can pass with missing frame reports. Reject the session if any move lacks a frame with an adjusted timestamp at or after departure and before arrival.

The first frame can overlap startup. These scripted jumps leave drag and fling performance untested. Allocation and memory readings cover the whole process.

For a separate correctness check, [run one settled work trial](../../checks/mosaic-trial/README.md#run-one-settled-work-trial). Wait for the matching `MosaicReady` and confirm the trial Activity still has focus before sending F12 once. If you verified the process identity and start time independently, [check the interval offline](../../checks/mosaic-trial/README.md#check-one-experimental-settled-launch-offline). A match checks the format only. Keep settled launches out of scheduled recordings.

For offline analysis, `telemetry_runs` in [check_mosaic_telemetry.py](../../scripts/check_mosaic_telemetry.py) keeps all five validated callback timestamps separate from the outer setup and drain bounds. Once `check_recording` finishes with `--processes`, pass its validated UTC `Recording` directly to [mosaic_pairs.py](../../scripts/mosaic_pairs.py) to confirm checked primers, exclude them from measured blocks, extract paired contrasts per block and classify deltas only against an explicit caller margin. Both checks verify format and synthetic fixtures only.

**Performance status.** The [Pixel 8 release measurements](../../benchmark/results/release-suite/README.md) compare Parchment Views with RecyclerView. In one API 35 emulator rehearsal, all 48 launches scheduled for 60 Hz passed the checks. An earlier session failed at launch 34 because no frame report covered the return move. Log checks alone cannot confirm the display rate throughout a run; on a physical Pixel 8 (API 37), a full 96-launch dual-rate 60 Hz and 120 Hz pilot passed with a continuous display-history trace, while multi-tier handset and 90 Hz panel confirmation remains open. Work counts alone cannot establish speed or parity.

### Check the assigned device before recording

For an API 35 emulator rehearsal, collect the six preflight readings after freezing the inputs and before opening the reader. After the [first process snapshot](../../checks/mosaic-trial/README.md#check-the-process-across-launches), review the display, thermal and battery readings before the first begin marker, even for a primer. Stop if they conflict with the plan.

### Check the preflight receipts offline

For this optional check, close the receipt file and save a second digest outside the recording before opening the reader. After recording, follow the protocol to add `--preflight-receipts` to the `--processes` command to match all six receipts. A match can still include a forced thermal status or a simulated unplug.

### Review display history separately

If you trace the display, check that the trace captures the sampler markers before recording. Review every launch and gap. Matching endpoints can hide sleep and wake. Missing coverage rules out a comparison. Keep slow frames.

## Embed a shelf with AndroidView
